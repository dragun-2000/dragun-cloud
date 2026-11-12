package vn.co.cake.ai.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import vn.co.cake.ai.dto.storechat.StoreChatProductCard;
import vn.co.cake.ai.dto.storechat.StoreChatRequest;
import vn.co.cake.ai.dto.storechat.StoreChatResponse;
import vn.co.cake.ai.dto.storechat.StoreChatVariationDto;
import vn.co.cake.ai.service.StoreChatService;
import vn.co.cake.ai.service.openai.OpenAIService;
import vn.co.cake.common.BaseConst;
import vn.co.cake.common.StringConst;
import vn.co.cake.entity.Account;
import vn.co.cake.entity.Product;
import vn.co.cake.entity.Variation;
import vn.co.cake.repository.AccountRepository;
import vn.co.cake.repository.ProductRepository;
import vn.co.cake.repository.VariationRepository;
import vn.co.cake.request.ProductSearchRequest;
import vn.co.cake.response.ProductResponse;
import vn.co.cake.security.user.UserLoginInfo;

import javax.servlet.http.HttpSession;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Tư vấn chỉ dựa data website:
 * SALE = discount &gt; 0; NEW IN / BEST SELLER / danh mục = categories.
 * Loại món cụ thể (áo phông, sơ mi…) → lọc name exact trước; không có mới gợi ý tương tự.
 */
@Slf4j
@Service
public class StoreChatServiceImpl implements StoreChatService {

    private static final int QUERY_LIMIT = 24;
    private static final int RESULT_LIMIT = 6;
    private static final String SESSION_LAST_SUGGESTED = "storeChat.lastSuggestedIds";
    private static final String SESSION_FOCUS_PRODUCT = "storeChat.focusProductId";
    private static final Pattern MAX_PRICE_PATTERN = Pattern.compile(
            "(?:dưới|tầm|khoảng|<=|<)\\s*([\\d][\\d.,]*)\\s*(k|nghìn|ngàn|triệu|tr|đ|vnd)?",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final List<String> SIZE_ORDER = Arrays.asList("S", "M", "L", "XL", "XXL", "XXXL", "2XL", "3XL");
    private static final Pattern SIZE_PATTERN = Pattern.compile("\\b(xxxl|xxl|xl|[sml])\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern HEIGHT_METER = Pattern.compile("(\\d)\\s*[mM]\\s*(\\d{1,2})");
    private static final Pattern HEIGHT_CM = Pattern.compile("(?:cao|chiều cao)\\s*(?:là|:)?\\s*(\\d{2,3})\\s*(?:cm)?", Pattern.CASE_INSENSITIVE);
    private static final Pattern HEIGHT_CM_PLAIN = Pattern.compile("(\\d{3})\\s*cm", Pattern.CASE_INSENSITIVE);
    private static final Pattern WEIGHT_KG = Pattern.compile("(?:nặng|cân nặng)?\\s*(\\d{2,3})\\s*kg", Pattern.CASE_INSENSITIVE);

    /** Ưu tiên loại cụ thể trước từ khóa chung như "áo". */
    private static final List<ProductTypeDef> PRODUCT_TYPES = Arrays.asList(
            new ProductTypeDef("áo phông", "TOP",
                    Arrays.asList("áo phông", "ao phong", "phông", "phong", "tee", "t-shirt", "tshirt", "logo tee"),
                    Arrays.asList("sơ mi", "somi", "oxford", "shirt")),
            new ProductTypeDef("sơ mi", "TOP",
                    Arrays.asList("sơ mi", "somi", "oxford"),
                    Arrays.asList("phông", "phong", "tee", "t-shirt", "tshirt", "hoodie", "nỉ", "sweat")),
            new ProductTypeDef("hoodie", "TOP",
                    Arrays.asList("hoodie"),
                    Arrays.asList("sơ mi", "somi", "oxford", "phông", "tee")),
            new ProductTypeDef("áo nỉ", "TOP",
                    Arrays.asList("áo nỉ", "ao ni", "nỉ", "sweater", "sweatshirt", "sweat"),
                    Arrays.asList("sơ mi", "somi", "oxford", "phông", "tee", "t-shirt")),
            new ProductTypeDef("quần jean", "BOTTOM",
                    Arrays.asList("quần jean", "quan jean", "jean", "jeans"),
                    Arrays.asList("kaki", "nỉ", "short")),
            new ProductTypeDef("quần kaki", "BOTTOM",
                    Arrays.asList("quần kaki", "quan kaki", "kaki"),
                    Arrays.asList("jean", "jeans")),
            new ProductTypeDef("oversize", null,
                    Arrays.asList("oversize"),
                    Arrays.asList())
    );

    private final ProductRepository productRepository;
    private final VariationRepository variationRepository;
    private final AccountRepository accountRepository;
    private final OpenAIService openAIService;
    private final ObjectMapper objectMapper;

    public StoreChatServiceImpl(ProductRepository productRepository,
                                VariationRepository variationRepository,
                                AccountRepository accountRepository,
                                OpenAIService openAIService) {
        this.productRepository = productRepository;
        this.variationRepository = variationRepository;
        this.accountRepository = accountRepository;
        this.openAIService = openAIService;
        this.objectMapper = new ObjectMapper();
    }

    @Override
    public StoreChatResponse chat(StoreChatRequest request, HttpSession session) {
        String userMessage = request != null ? StringUtils.trimToEmpty(request.getMessage()) : "";
        BodyProfile body = resolveBodyProfile(request, session, userMessage);
        DialogueState state = loadDialogueState(session, request);
        boolean openingTurn = hasNoDialogueContext(state, request);
        OpeningRoute openingRoute = openingTurn ? routeOpeningTurnWithAi(userMessage) : null;

        if (openingRoute != null && openingRoute.scope != OpeningScope.PRODUCT) {
            log.info("Store chat opening route scope={}", openingRoute.scope);
            String reply = openingRoute.reply;
            if (StringUtils.isBlank(reply)) {
                reply = generateNaturalReplyWithoutCatalog(userMessage, request, body);
            }
            if (StringUtils.isBlank(reply)) {
                reply = socialFallbackText(mapOpeningToIntent(openingRoute.scope));
            }
            return textOnlyResponse(reply, body);
        }

        ChatIntent intent = classify(userMessage);
        if (openingRoute != null && openingRoute.scope == OpeningScope.PRODUCT) {
            enrichIntentFromOpeningRoute(intent, openingRoute, userMessage);
        }

        if (isSocialIntent(intent.type)) {
            return buildSocialResponse(intent.type, body, userMessage, request);
        }

        TurnType turnType = resolveTurnType(userMessage, intent, body, state);
        Long focusProductId = resolveFocusProductId(turnType, state, userMessage);
        TurnCatalog turnCatalog = resolveCatalogForTurn(turnType, intent, state, focusProductId, userMessage);

        log.info("Store chat turn={}, intent={}, productType={}, mode={}, catalogHits={}, focus={}, height={}, weight={}",
                turnType, intent.type, intent.productTypeLabel, turnCatalog.mode, turnCatalog.products.size(),
                focusProductId, body.height, body.weight);

        if (turnType == TurnType.BROWSE && turnCatalog.products.isEmpty()) {
            if (openingTurn || isWeakProductQuery(userMessage, intent)) {
                String natural = generateNaturalReplyWithoutCatalog(userMessage, request, body);
                if (StringUtils.isNotBlank(natural)) {
                    return textOnlyResponse(natural, body);
                }
            }
            return textOnlyResponse(emptyReply(intent), body);
        }

        List<Product> catalog = turnCatalog.products;
        List<Product> shown = catalog.stream().limit(RESULT_LIMIT).collect(Collectors.toList());
        boolean sizeTurn = turnType == TurnType.SIZE_CLARIFY
                || turnType == TurnType.SIZE_ON_PRODUCT
                || turnType == TurnType.BODY_UPDATE;
        boolean needBodyInfo = sizeTurn && !body.complete();
        boolean similar = turnCatalog.mode == QueryMode.SIMILAR && turnType == TurnType.BROWSE;

        String factualReply = turnType == TurnType.SIZE_CLARIFY
                ? sizeClarifyFallback(state.lastProducts, body)
                : factualReply(intent, turnCatalog, shown);
        if (needBodyInfo && turnType != TurnType.SIZE_CLARIFY) {
            factualReply += askBodyQuestion(body);
        }

        Map<Long, String> recommendedSizes = new LinkedHashMap<>();
        List<Product> ranked = shown;
        String reply = factualReply;
        try {
            String aiJson = openAIService.callGPT(
                    buildSystemPrompt(turnType, intent, body, turnCatalog.mode),
                    buildUserPrompt(userMessage, shown, request, intent, body, turnType, turnCatalog.mode,
                            focusProductId, state.lastProducts, intent.maxPrice));
            AiPick pick = parseAiPick(aiJson);
            if (turnType == TurnType.SIZE_CLARIFY) {
                pick.productIds = new ArrayList<>();
                ranked = new ArrayList<>();
            } else {
                ranked = rankWithinCatalog(pick, shown);
            }
            recommendedSizes = resolveRecommendedSizes(ranked, pick, body);
            reply = StringUtils.isNotBlank(pick.reply) ? pick.reply : factualReply;
            if (needBodyInfo && !reply.contains("chiều cao") && !reply.contains("cân nặng")) {
                reply += askBodyQuestion(body);
            }
            if (similar && !reply.toLowerCase(Locale.ROOT).contains("tương tự")
                    && !reply.toLowerCase(Locale.ROOT).contains("không có")) {
                reply = similarPrefix(intent) + " " + reply;
            }
        } catch (Exception e) {
            log.warn("Store chat AI skipped, returning fallback: {}", e.getMessage());
            if (turnType == TurnType.SIZE_CLARIFY) {
                ranked = new ArrayList<>();
            } else if (!shown.isEmpty()) {
                ranked = shown;
                recommendedSizes = resolveRecommendedSizes(shown, new AiPick(), body);
            }
        }

        updateDialogueSession(session, turnType, ranked, focusProductId);

        List<StoreChatProductCard> cards = turnType == TurnType.SIZE_CLARIFY
                ? new ArrayList<>()
                : toCards(ranked, recommendedSizes);

        return StoreChatResponse.builder()
                .message(reply)
                .products(cards)
                .needBodyInfo(needBodyInfo)
                .similarSuggestion(similar)
                .height(body.height)
                .weight(body.weight)
                .build();
    }

    private ChatIntent classify(String message) {
        ChatIntent intent = new ChatIntent();
        if (StringUtils.isBlank(message)) {
            intent.type = IntentType.NEW_IN;
            intent.navCategory = StringConst.NEW_IN;
            return intent;
        }
        String lower = message.toLowerCase(Locale.ROOT);

        IntentType social = detectSocialIntent(lower, message);
        if (social != null) {
            intent.type = social;
            return intent;
        }

        intent.maxPrice = parseMaxPriceVnd(lower);

        ProductTypeDef productType = detectProductType(lower);
        if (productType != null) {
            intent.productTypeLabel = productType.label;
            intent.matchTokens = productType.matchTokens;
            intent.excludeTokens = productType.excludeTokens;
            intent.nameKeyword = productType.primarySearchToken();
            intent.shopHint = productType.shopHint;
        } else {
            intent.shopHint = inferShopCategory(lower);
        }

        if (containsAny(lower, "sale", "giảm giá", "giam gia", "khuyến mãi", "khuyen mai", "đang sale")) {
            intent.type = IntentType.SALE;
            intent.navCategory = "SALE";
        } else if (containsAny(lower, "hàng mới", "hang moi", "new in", "mới về", "moi ve", "newin")
                && productType == null) {
            intent.type = IntentType.NEW_IN;
            intent.navCategory = StringConst.NEW_IN;
        } else if (containsAny(lower, "best seller", "bán chạy", "ban chay", "bestseller")
                && productType == null) {
            intent.type = IntentType.NAV;
            intent.navCategory = "BEST SELLER";
        } else if (productType != null) {
            // Loại món cụ thể luôn SEARCH theo tên — không đổ cả TOP
            intent.type = IntentType.SEARCH;
        } else if (StringUtils.isNotBlank(intent.shopHint)) {
            intent.type = IntentType.NAV;
            intent.navCategory = intent.shopHint;
        } else {
            intent.type = IntentType.SEARCH;
            intent.nameKeyword = extractGenericKeyword(lower);
        }

        if (StringUtils.isBlank(intent.nameKeyword) && productType == null) {
            intent.nameKeyword = extractNameKeywordLegacy(lower, intent);
        }
        intent.size = extractSize(lower);
        intent.color = extractColor(lower);
        return intent;
    }

    private ProductTypeDef detectProductType(String lower) {
        for (ProductTypeDef def : PRODUCT_TYPES) {
            for (String token : def.matchTokens) {
                if (lower.contains(token)) {
                    // "shirt" trong t-shirt không phải sơ mi
                    if ("shirt".equals(token) && (lower.contains("t-shirt") || lower.contains("tshirt"))) {
                        continue;
                    }
                    return def;
                }
            }
        }
        // sơ mi: thêm "shirt" khi không phải t-shirt
        if (lower.contains("shirt") && !lower.contains("t-shirt") && !lower.contains("tshirt")) {
            return PRODUCT_TYPES.stream().filter(d -> "sơ mi".equals(d.label)).findFirst().orElse(null);
        }
        return null;
    }

    private String extractNameKeywordLegacy(String lower, ChatIntent intent) {
        if (lower.contains("oversize")) return "oversize";
        if (lower.contains("hoodie")) return "hoodie";
        if (lower.contains("sơ mi") || lower.contains("somi") || lower.contains("oxford")) return "sơ mi";
        if (lower.contains("jean")) return "jean";
        if (lower.contains("kaki")) return "kaki";
        if (lower.contains("sweater") || lower.contains("nỉ") || lower.contains("sweat")) return "sweat";
        if (intent.type == IntentType.SEARCH) {
            return extractGenericKeyword(lower);
        }
        return null;
    }

    private String extractGenericKeyword(String lower) {
        String cleaned = lower.replaceAll("[^\\p{L}\\p{N}\\s-]", " ").trim();
        cleaned = cleaned.replaceAll("\\b(tôi|mình|muốn|tìm|cho|mặc|size|của|bạn|gợi ý|goi y|xem|mua|tư vấn|tu van)\\b", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return StringUtils.isBlank(cleaned) ? null : StringUtils.abbreviate(cleaned, 40);
    }

    private String extractSize(String lower) {
        Matcher matcher = SIZE_PATTERN.matcher(lower);
        if (matcher.find()) {
            return matcher.group(1).toUpperCase(Locale.ROOT);
        }
        return null;
    }

    private String extractColor(String lower) {
        if (lower.contains("đen") || lower.contains("black")) return "BLACK";
        if (lower.contains("trắng") || lower.contains("white")) return "WHITE";
        if (lower.contains("be") || lower.contains("beige")) return null;
        if (lower.contains("xám") || lower.contains("gray") || lower.contains("grey")) return "GRAY";
        if (lower.contains("xanh dương") || lower.contains("navy") || lower.contains("blue")) return "BLUE";
        if (lower.contains("xanh lá") || lower.contains("green")) return "GREEN";
        if (lower.contains("đỏ") || lower.contains("red")) return "RED";
        if (lower.contains("hồng") || lower.contains("pink")) return "PINK";
        if (lower.contains("vàng") || lower.contains("yellow")) return "YELLOW";
        if (lower.contains("cam") || lower.contains("orange")) return "ORANGE";
        if (lower.contains("tím") || lower.contains("purple")) return "PURPLE";
        return null;
    }

    private QueryResult resolveProducts(ChatIntent intent) {
        if (hasProductTypeFilter(intent)) {
            List<Product> exact = queryExactByProductType(intent);
            if (!exact.isEmpty()) {
                return new QueryResult(QueryMode.EXACT, exact);
            }
            List<Product> similar = querySimilar(intent);
            return new QueryResult(QueryMode.SIMILAR, similar);
        }
        List<Product> products = queryByCategoryOrSearch(intent);
        return new QueryResult(QueryMode.EXACT, products);
    }

    private boolean hasProductTypeFilter(ChatIntent intent) {
        return intent.matchTokens != null && !intent.matchTokens.isEmpty();
    }

    private List<Product> queryExactByProductType(ChatIntent intent) {
        Map<Long, Product> unique = new LinkedHashMap<>();
        List<String> searchTokens = new ArrayList<>();
        for (String token : intent.matchTokens) {
            if (StringUtils.isNotBlank(token) && token.length() >= 3 && !searchTokens.contains(token)) {
                searchTokens.add(token);
            }
        }
        if (searchTokens.isEmpty() && StringUtils.isNotBlank(intent.nameKeyword)) {
            searchTokens.add(intent.nameKeyword);
        }
        for (String token : searchTokens) {
            ProductSearchRequest search = new ProductSearchRequest();
            search.setName(token);
            if (intent.type == IntentType.SALE) {
                search.setCategory("SALE");
            }
            applySizeColor(search, intent);
            for (Product p : fetch(search)) {
                unique.putIfAbsent(p.getId(), p);
            }
        }
        List<Product> products = new ArrayList<>(unique.values());
        if (intent.type == IntentType.SALE) {
            products = products.stream().filter(this::isOnSale).collect(Collectors.toList());
        }
        return products.stream()
                .filter(p -> matchesProductType(p, intent))
                .filter(p -> !excludedByTokens(p, intent.excludeTokens))
                .collect(Collectors.toList());
    }

    private List<Product> querySimilar(ChatIntent intent) {
        ProductSearchRequest search = new ProductSearchRequest();
        if (StringUtils.isNotBlank(intent.shopHint)) {
            search.setCategory(intent.shopHint);
        } else if (intent.type == IntentType.SALE) {
            search.setCategory("SALE");
        }
        applySizeColor(search, intent);
        List<Product> products = fetch(search);
        if (intent.type == IntentType.SALE) {
            products = products.stream().filter(this::isOnSale).collect(Collectors.toList());
        }
        if (StringUtils.isNotBlank(intent.shopHint)) {
            products = products.stream().filter(p -> hasCategory(p, intent.shopHint)).collect(Collectors.toList());
        }
        // Gợi ý tương tự: cùng danh mục nhưng loại trừ loại lệch (vd hỏi phông thì bỏ sơ mi)
        return products.stream()
                .filter(p -> !matchesProductType(p, intent))
                .filter(p -> !excludedByTokens(p, intent.excludeTokens))
                .collect(Collectors.toList());
    }

    private List<Product> queryByCategoryOrSearch(ChatIntent intent) {
        ProductSearchRequest search = new ProductSearchRequest();
        if (StringUtils.isNotBlank(intent.navCategory)) {
            search.setCategory(intent.navCategory);
        }
        if (StringUtils.isNotBlank(intent.nameKeyword)
                && (intent.type == IntentType.SEARCH || intent.type == IntentType.SALE)) {
            search.setName(intent.nameKeyword);
        }
        applySizeColor(search, intent);
        List<Product> products = fetch(search);

        if (intent.type == IntentType.SALE) {
            products = products.stream().filter(this::isOnSale).collect(Collectors.toList());
            if (StringUtils.isNotBlank(intent.shopHint)) {
                List<Product> inShop = products.stream()
                        .filter(p -> hasCategory(p, intent.shopHint))
                        .collect(Collectors.toList());
                if (!inShop.isEmpty()) {
                    products = inShop;
                }
            }
        }
        if (intent.type == IntentType.NEW_IN) {
            products = products.stream().filter(p -> hasCategory(p, StringConst.NEW_IN)).collect(Collectors.toList());
        }
        if (intent.type == IntentType.NAV && StringUtils.isNotBlank(intent.navCategory)) {
            products = products.stream().filter(p -> hasCategory(p, intent.navCategory)).collect(Collectors.toList());
        }
        return products;
    }

    private void applySizeColor(ProductSearchRequest search, ChatIntent intent) {
        if (StringUtils.isNotBlank(intent.size)) {
            search.setSizeProduct(intent.size);
        }
        if (StringUtils.isNotBlank(intent.color)) {
            search.setColor(intent.color);
        }
    }

    private boolean matchesProductType(Product product, ChatIntent intent) {
        if (intent.matchTokens == null || intent.matchTokens.isEmpty()) {
            return true;
        }
        String name = product.getName() == null ? "" : product.getName().toLowerCase(Locale.ROOT);
        for (String token : intent.matchTokens) {
            if ("shirt".equals(token) && (name.contains("t-shirt") || name.contains("tshirt"))) {
                continue;
            }
            if (name.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private boolean excludedByTokens(Product product, List<String> excludeTokens) {
        if (excludeTokens == null || excludeTokens.isEmpty()) {
            return false;
        }
        String name = product.getName() == null ? "" : product.getName().toLowerCase(Locale.ROOT);
        for (String token : excludeTokens) {
            if ("shirt".equals(token) && (name.contains("t-shirt") || name.contains("tshirt"))) {
                continue;
            }
            if (name.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private List<Product> fetch(ProductSearchRequest search) {
        Page<Product> page = productRepository.getAllByCondition(search, PageRequest.of(0, QUERY_LIMIT), false);
        return page.getContent();
    }

    private boolean isOnSale(Product product) {
        return product.getDiscount() != null && product.getDiscount().compareTo(BigDecimal.ZERO) > 0;
    }

    private boolean hasCategory(Product product, String category) {
        return product.getCategories() != null
                && product.getCategories().toLowerCase(Locale.ROOT).contains(category.toLowerCase(Locale.ROOT));
    }

    /** Chỉ xếp hạng trong catalog đã lọc — không pad thêm SP ngoài list AI chọn. */
    private List<Product> rankWithinCatalog(AiPick pick, List<Product> catalog) {
        Map<Long, Product> byId = catalog.stream()
                .collect(Collectors.toMap(Product::getId, p -> p, (a, b) -> a, LinkedHashMap::new));
        List<Product> ranked = new ArrayList<>();
        if (pick.productIds != null) {
            for (Long id : pick.productIds) {
                Product p = byId.get(id);
                if (p != null && ranked.stream().noneMatch(x -> x.getId() == p.getId())) {
                    ranked.add(p);
                }
                if (ranked.size() >= RESULT_LIMIT) {
                    break;
                }
            }
        }
        if (ranked.isEmpty()) {
            return catalog.stream().limit(RESULT_LIMIT).collect(Collectors.toList());
        }
        return ranked;
    }

    private String factualReply(ChatIntent intent, TurnCatalog turnCatalog, List<Product> shown) {
        if (turnCatalog.mode == QueryMode.SIMILAR) {
            return similarPrefix(intent)
                    + " Mình gợi ý " + shown.size()
                    + " món gần đúng trong cùng nhóm. Bấm Xem hoặc Thêm giỏ nếu bạn muốn.";
        }
        if (StringUtils.isNotBlank(intent.productTypeLabel)) {
            return "Có " + turnCatalog.products.size() + " món \"" + intent.productTypeLabel
                    + "\" khớp yêu cầu. Gửi bạn " + shown.size()
                    + " món. Bấm Xem để vào chi tiết hoặc Thêm giỏ để mua.";
        }
        String source;
        switch (intent.type) {
            case SALE:
                source = "các sản phẩm đang SALE trên website";
                break;
            case NEW_IN:
                source = "nhóm NEW IN trên website";
                break;
            case NAV:
                source = "danh mục " + intent.navCategory + " trên website";
                break;
            default:
                source = "kết quả tìm theo tên trên website";
        }
        return "Mình lấy đúng " + source + ". Có " + turnCatalog.products.size() + " món khớp, gửi bạn "
                + shown.size() + " món. Bấm Xem để vào chi tiết hoặc Thêm giỏ để mua.";
    }

    private String similarPrefix(ChatIntent intent) {
        String label = StringUtils.defaultIfBlank(intent.productTypeLabel, "sản phẩm bạn hỏi");
        return "Hiện không có \"" + label + "\" khớp đúng yêu cầu.";
    }

    private String emptyReply(ChatIntent intent) {
        if (StringUtils.isNotBlank(intent.productTypeLabel)) {
            return "Hiện không có \"" + intent.productTypeLabel
                    + "\" và cũng chưa có món tương tự phù hợp. Bạn thử từ khóa khác giúp mình nhé.";
        }
        switch (intent.type) {
            case SALE:
                return "Hiện không có sản phẩm đang giảm giá. Bạn xem NEW IN hoặc tìm theo tên giúp mình nhé.";
            case NEW_IN:
                return "Hiện chưa có sản phẩm trong nhóm NEW IN. Bạn thử BEST SELLER hoặc tìm theo tên nhé.";
            case NAV:
                return "Hiện chưa có sản phẩm trong danh mục " + intent.navCategory + ".";
            default:
                return "Không tìm thấy sản phẩm khớp trên website. Bạn thử tên gần đúng hơn (ví dụ: jean, sơ mi, áo phông).";
        }
    }

    private String buildSystemPrompt(TurnType turnType, ChatIntent intent, BodyProfile body, QueryMode mode) {
        String persona = "Bạn là nhân viên nữ tư vấn bán hàng tại De Basé. Xưng em, gọi khách anh/chị.\n";
        String sizeRule = body.complete()
                ? "Khách có chiều cao " + body.height + "cm, cân nặng " + body.weight + "kg.\n" +
                  "BẮT BUỘC chọn size từ BẢNG ĐO (description_size) của từng sản phẩm, không đoán bừa.\n" +
                  "Thứ tự rộng: S→M→L→XL→XXL. Trả sizes {\"productId\":\"M\"} với size CÓ TRONG sizes của sản phẩm.\n"
                : "Khách CHƯA có chiều cao/cân nặng. ĐỪNG chọn size mặc định (đặc biệt không gắn XL).\n" +
                  "Hãy hỏi thêm chiều cao (cm) và cân nặng (kg) để tư vấn size từ bảng đo sản phẩm.\n";
        String turnRule;
        switch (turnType) {
            case SIZE_CLARIFY:
                turnRule = "turnType=SIZE_CLARIFY: Hỏi khách chọn món trong LAST_SUGGESTED hoặc gõ tên SP. "
                        + "BẮT BUỘC productIds=[] — không gợi ý lại list browse.\n";
                break;
            case REFINE:
                turnRule = "turnType=REFINE: Chỉ recommend id trong CATALOG (món khớp tên). Không kéo lại cả nhóm cũ.\n";
                break;
            case SIZE_ON_PRODUCT:
            case BODY_UPDATE:
                turnRule = "turnType=" + turnType + ": Chỉ tư vấn đúng món trong CATALOG (focus). "
                        + "Size phải thuộc sizes của SP.\n";
                break;
            default:
                String modeRule = mode == QueryMode.SIMILAR
                        ? "mode=SIMILAR: catalog là gợi ý thay thế. Reply PHẢI nói rõ không có đúng loại khách hỏi rồi mới gợi ý tương tự.\n"
                        : "mode=EXACT: catalog đã khớp đúng loại khách hỏi. Chỉ recommend các id này.\n";
                String typeRule = StringUtils.isNotBlank(intent.productTypeLabel)
                        ? "Khách hỏi: \"" + intent.productTypeLabel + "\". CẤM recommend sản phẩm lệch loại.\n"
                        : "";
                turnRule = "turnType=BROWSE: " + modeRule + typeRule
                        + "Không hỏi size trừ khi khách đã hỏi size (lượt size tách riêng).\n";
        }
        return persona + turnRule +
                "Nguồn SP: SALE=discount>0; NEW IN/BEST SELLER/TOP/BOTTOM=categories; search=name.\n" +
                sizeRule +
                "CHỈ dùng productId trong catalog. CẤM bịa sản phẩm.\n" +
                "JSON thuần: {\"reply\":\"...\",\"productIds\":[1,2],\"sizes\":{\"1\":\"M\",\"2\":\"L\"}}\n";
    }

    private String buildUserPrompt(String message, List<Product> candidates, StoreChatRequest request,
                                   ChatIntent intent, BodyProfile body, TurnType turnType, QueryMode mode,
                                   Long focusProductId, List<Product> lastSuggested, Integer maxPrice) {
        StringBuilder sb = new StringBuilder();
        sb.append("turnType=").append(turnType)
                .append(" | mode=").append(mode)
                .append(" | Intent: ").append(intent.type)
                .append(" | productType=").append(intent.productTypeLabel)
                .append(" | nav=").append(intent.navCategory)
                .append(" | name=").append(intent.nameKeyword);
        if (focusProductId != null) {
            sb.append(" | focusProductId=").append(focusProductId);
        }
        sb.append("\n");
        if (intent.matchTokens != null && !intent.matchTokens.isEmpty()) {
            sb.append("matchTokens=").append(intent.matchTokens)
                    .append(" | excludeTokens=").append(intent.excludeTokens).append("\n");
        }
        if (maxPrice != null && maxPrice > 0) {
            sb.append("maxPrice=").append(maxPrice).append(" VND\n");
        }
        if (body.complete()) {
            sb.append("Khách: ").append(body.height).append("cm / ").append(body.weight).append("kg")
                    .append(" (nguồn: ").append(body.source).append(")\n");
        } else {
            sb.append("Số đo khách: chưa đủ cm/kg\n");
        }
        sb.append("Câu hỏi: ").append(message).append("\n\n");
        if (request != null && request.getConversationHistory() != null && !request.getConversationHistory().isEmpty()) {
            sb.append("HISTORY:\n");
            int start = Math.max(0, request.getConversationHistory().size() - 4);
            for (int i = start; i < request.getConversationHistory().size(); i++) {
                Map<String, String> turn = request.getConversationHistory().get(i);
                sb.append(turn.getOrDefault("role", "user")).append(": ")
                        .append(turn.getOrDefault("content", "")).append("\n");
            }
            sb.append("\n");
        }
        if (turnType != TurnType.BROWSE && lastSuggested != null && !lastSuggested.isEmpty()) {
            sb.append("LAST_SUGGESTED (tham chiếu, không phải catalog mới):\n");
            for (Product p : lastSuggested) {
                sb.append("- id=").append(p.getId()).append(" | ").append(p.getName()).append("\n");
            }
            sb.append("\n");
        }
        sb.append("CATALOG:\n");
        if (candidates == null || candidates.isEmpty()) {
            sb.append("(empty — productIds phải [])\n");
        } else {
            for (Product p : candidates) {
                ProductResponse view = new ProductResponse(p);
                sb.append("- id=").append(p.getId())
                        .append(" | ").append(p.getName())
                        .append(" | giá=").append(view.getDiscountPriceDisplay())
                        .append(" | sizes=").append(StringUtils.defaultString(p.getSizes()))
                        .append(" | discount%=").append(p.getDiscount())
                        .append(" | categories=").append(StringUtils.defaultString(p.getCategories()))
                        .append("\n  BẢNG ĐO (description_size): ")
                        .append(trimSizeChart(p.getDescriptionSize()))
                        .append("\n");
            }
        }
        return sb.toString();
    }

    private AiPick parseAiPick(String aiJson) {
        AiPick pick = new AiPick();
        try {
            String json = extractJson(aiJson);
            JsonNode root = objectMapper.readTree(json);
            pick.reply = root.path("reply").asText("");
            JsonNode ids = root.path("productIds");
            if (ids.isArray()) {
                pick.productIds = new ArrayList<>();
                for (JsonNode idNode : ids) {
                    if (idNode.isNumber()) {
                        pick.productIds.add(idNode.asLong());
                    } else if (idNode.isTextual() && StringUtils.isNumeric(idNode.asText())) {
                        pick.productIds.add(Long.parseLong(idNode.asText()));
                    }
                }
            }
            pick.sizesByProductId = new LinkedHashMap<>();
            JsonNode sizes = root.path("sizes");
            if (sizes.isObject()) {
                sizes.fields().forEachRemaining(entry -> {
                    if (StringUtils.isNumeric(entry.getKey())) {
                        pick.sizesByProductId.put(Long.parseLong(entry.getKey()), entry.getValue().asText());
                    }
                });
            }
        } catch (Exception e) {
            log.warn("Cannot parse store-chat AI JSON: {}", e.getMessage());
        }
        return pick;
    }

    private String extractJson(String response) {
        if (StringUtils.isBlank(response)) {
            return "{}";
        }
        String trimmed = response.trim();
        int start = trimmed.indexOf("{");
        int end = trimmed.lastIndexOf("}");
        if (start >= 0 && end > start) {
            return trimmed.substring(start, end + 1);
        }
        return trimmed;
    }

    private List<StoreChatProductCard> toCards(List<Product> products, Map<Long, String> recommendedSizes) {
        List<StoreChatProductCard> cards = new ArrayList<>();
        if (products == null) {
            return cards;
        }
        for (Product product : products) {
            String rec = recommendedSizes != null ? recommendedSizes.get(product.getId()) : null;
            cards.add(toCard(product, rec));
        }
        return cards;
    }

    private StoreChatProductCard toCard(Product product, String recommendedSize) {
        ProductResponse view = new ProductResponse(product);
        List<StoreChatVariationDto> variations = new ArrayList<>();
        if (StringUtils.isNotBlank(product.getProductPancakeId())) {
            List<Variation> vars = variationRepository.findAllByPancakeProductId(product.getProductPancakeId());
            if (vars != null) {
                for (Variation v : vars) {
                    if (v.isDeleted()) {
                        continue;
                    }
                    variations.add(StoreChatVariationDto.builder()
                            .variationId(v.getVariationId())
                            .color(v.getColor())
                            .size(v.getSize())
                            .type(v.getType())
                            .image(v.getImage())
                            .remainQuantity(v.getRemainQuantity())
                            .build());
                }
            }
        }
        List<String> types = new ArrayList<>();
        if (StringUtils.isNotBlank(product.getTypes())) {
            types = Arrays.stream(product.getTypes().split(","))
                    .map(String::trim)
                    .filter(StringUtils::isNotBlank)
                    .distinct()
                    .collect(Collectors.toList());
        }
        return StoreChatProductCard.builder()
                .id(product.getId())
                .name(product.getName())
                .image(product.getImage())
                .priceDisplay(view.getPriceDisplay())
                .discountPriceDisplay(view.getDiscountPriceDisplay())
                .finalPrice(view.getFinalPrice())
                .hasDiscount(view.isHasDiscount())
                .outStock(view.isOutStock())
                .detailUrl("/products?id=" + product.getId())
                .colors(view.getColors())
                .sizes(sortSizes(view.getSizes()))
                .types(types)
                .variations(variations)
                .recommendedSize(recommendedSize)
                .build();
    }

    private boolean containsAny(String text, String... tokens) {
        for (String token : tokens) {
            if (text.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private enum IntentType {
        GREETING, THANKS, HELP, OUT_OF_SCOPE,
        SALE, NEW_IN, NAV, SEARCH
    }

    private enum TurnType {
        BROWSE, SIZE_CLARIFY, REFINE, SIZE_ON_PRODUCT, BODY_UPDATE
    }

    private enum QueryMode {
        EXACT, SIMILAR
    }

    /** Phạm vi tin mở — LLM định tuyến trước khi browse DB. */
    private enum OpeningScope {
        PRODUCT, GREETING, THANKS, HELP, OFF_TOPIC, CASUAL
    }

    private static class QueryResult {
        private final QueryMode mode;
        private final List<Product> products;

        QueryResult(QueryMode mode, List<Product> products) {
            this.mode = mode;
            this.products = products != null ? products : new ArrayList<>();
        }
    }

    private static class ProductTypeDef {
        private final String label;
        private final String shopHint;
        private final List<String> matchTokens;
        private final List<String> excludeTokens;

        ProductTypeDef(String label, String shopHint, List<String> matchTokens, List<String> excludeTokens) {
            this.label = label;
            this.shopHint = shopHint;
            this.matchTokens = matchTokens;
            this.excludeTokens = excludeTokens;
        }

        String primarySearchToken() {
            // Token ngắn để DB contains: "phông", "tee", "sơ mi"...
            for (String t : matchTokens) {
                if (t.length() >= 3 && !t.contains(" ")) {
                    return t;
                }
            }
            return matchTokens.isEmpty() ? label : matchTokens.get(0);
        }
    }

    private static class ChatIntent {
        private IntentType type = IntentType.SEARCH;
        private String navCategory;
        private String nameKeyword;
        private String size;
        private String color;
        private String shopHint;
        private String productTypeLabel;
        private List<String> matchTokens;
        private List<String> excludeTokens;
        private Integer maxPrice;
    }

    private static class DialogueState {
        private final List<Long> lastSuggestedIds;
        private final List<Product> lastProducts;
        private final Long focusProductId;

        DialogueState(List<Long> lastSuggestedIds, List<Product> lastProducts, Long focusProductId) {
            this.lastSuggestedIds = lastSuggestedIds != null ? lastSuggestedIds : new ArrayList<>();
            this.lastProducts = lastProducts != null ? lastProducts : new ArrayList<>();
            this.focusProductId = focusProductId;
        }
    }

    private static class TurnCatalog {
        private final QueryMode mode;
        private final List<Product> products;

        TurnCatalog(QueryMode mode, List<Product> products) {
            this.mode = mode;
            this.products = products != null ? products : new ArrayList<>();
        }
    }

    private static class OpeningRoute {
        private OpeningScope scope = OpeningScope.PRODUCT;
        private String reply;
        private String productKeywords;
    }

    private boolean hasNoDialogueContext(DialogueState state, StoreChatRequest request) {
        if (state == null || !state.lastProducts.isEmpty() || state.focusProductId != null) {
            return false;
        }
        if (request != null && request.getContextProductIds() != null && !request.getContextProductIds().isEmpty()) {
            return false;
        }
        if (request != null && request.getConversationHistory() != null) {
            long userTurns = request.getConversationHistory().stream()
                    .filter(t -> "user".equalsIgnoreCase(t.getOrDefault("role", "")))
                    .count();
            return userTurns <= 1;
        }
        return true;
    }

    private OpeningRoute routeOpeningTurnWithAi(String message) {
        if (StringUtils.isBlank(message)) {
            return null;
        }
        try {
            String system = "Bạn định tuyến TIN NHẮN ĐẦU (chưa có sản phẩm trước đó) cho chat De Basé — thời trang nam.\n"
                    + "Trả JSON thuần: {\"scope\":\"PRODUCT|GREETING|THANKS|HELP|OFF_TOPIC|CASUAL\","
                    + "\"reply\":string|null,\"productKeywords\":string|null}\n"
                    + "PRODUCT: khách muốn tìm/mua/xem đồ (loại món, sale, new in, ngân sách…). reply=null.\n"
                    + "CASUAL: tám chuyện, thời tiết, cảm xúc (vd trời nóng) — reply 1–2 câu tiếng Việt tự nhiên, "
                    + "xưng em gọi anh, gợi ý nhẹ mặc gì phù hợp, KHÔNG nói 'không tìm thấy sản phẩm'.\n"
                    + "OFF_TOPIC: chính trị, tin tức không liên quan — reply lịch sự, kéo về thời trang De Basé.\n"
                    + "GREETING/THANKS/HELP: reply tự nhiên, không máy móc.\n"
                    + "productKeywords: chỉ khi scope=PRODUCT, cụm ngắn để tìm SP (vd: áo phông, sale).\n";
            String user = "Tin khách: " + message;
            return parseOpeningRoute(openAIService.callGPT(system, user));
        } catch (Exception e) {
            log.warn("Opening turn router skipped: {}", e.getMessage());
            return ruleBasedOpeningRoute(message);
        }
    }

    private OpeningRoute ruleBasedOpeningRoute(String message) {
        String lower = message.toLowerCase(Locale.ROOT);
        if (looksLikeProductBrowse(lower)) {
            return null;
        }
        OpeningRoute route = new OpeningRoute();
        if (isMostlyGreeting(lower, message)) {
            route.scope = OpeningScope.GREETING;
            route.reply = socialFallbackText(IntentType.GREETING);
            return route;
        }
        if (containsAny(lower, "cảm ơn", "cam on", "thanks")) {
            route.scope = OpeningScope.THANKS;
            route.reply = socialFallbackText(IntentType.THANKS);
            return route;
        }
        if (isCasualSmallTalk(lower)) {
            route.scope = OpeningScope.CASUAL;
            route.reply = null;
            return route;
        }
        return null;
    }

    private boolean isCasualSmallTalk(String lower) {
        return containsAny(lower, "trời nóng", "tro i nong", "nóng quá", "nong qua", "nắng quá", "nang qua",
                "trời lạnh", "tro i lanh", "mưa", "mua troi", "mệt quá", "met qua", "chán quá", "buồn")
                && !looksLikeProductBrowse(lower);
    }

    private OpeningRoute parseOpeningRoute(String aiJson) {
        OpeningRoute route = new OpeningRoute();
        try {
            JsonNode root = objectMapper.readTree(extractJson(aiJson));
            String scopeRaw = root.path("scope").asText("PRODUCT").toUpperCase(Locale.ROOT);
            route.scope = OpeningScope.valueOf(scopeRaw);
            JsonNode replyNode = root.path("reply");
            route.reply = replyNode.isMissingNode() || replyNode.isNull() ? null : replyNode.asText();
            JsonNode kw = root.path("productKeywords");
            route.productKeywords = kw.isMissingNode() || kw.isNull() ? null : StringUtils.trimToNull(kw.asText());
        } catch (Exception e) {
            log.warn("Cannot parse opening route JSON: {}", e.getMessage());
            return null;
        }
        return route;
    }

    private void enrichIntentFromOpeningRoute(ChatIntent intent, OpeningRoute route, String message) {
        if (intent == null || route == null || StringUtils.isBlank(route.productKeywords)) {
            return;
        }
        String lower = message.toLowerCase(Locale.ROOT);
        ProductTypeDef type = detectProductType(route.productKeywords.toLowerCase(Locale.ROOT));
        if (type == null) {
            type = detectProductType(lower);
        }
        if (type != null) {
            intent.productTypeLabel = type.label;
            intent.matchTokens = type.matchTokens;
            intent.excludeTokens = type.excludeTokens;
            intent.nameKeyword = type.primarySearchToken();
            intent.shopHint = type.shopHint;
            intent.type = IntentType.SEARCH;
        } else if (StringUtils.isBlank(intent.nameKeyword)) {
            intent.nameKeyword = StringUtils.abbreviate(route.productKeywords, 40);
            intent.type = IntentType.SEARCH;
        }
    }

    private boolean isWeakProductQuery(String message, ChatIntent intent) {
        if (StringUtils.isNotBlank(intent.productTypeLabel)) {
            return false;
        }
        if (intent.type == IntentType.SALE || intent.type == IntentType.NEW_IN || intent.type == IntentType.NAV) {
            return false;
        }
        return !looksLikeProductBrowse(message.toLowerCase(Locale.ROOT));
    }

    private String generateNaturalReplyWithoutCatalog(String userMessage, StoreChatRequest request, BodyProfile body) {
        try {
            String system = "Bạn là nhân viên nữ tư vấn De Basé (thời trang nam). Xưng em, gọi khách anh.\n"
                    + "Khách vừa nhắn nhưng chưa có sản phẩm khớp trong catalog.\n"
                    + "Trả lời 1–3 câu tự nhiên, đồng cảm nếu cần, gợi ý hướng tìm đồ (áo phông, sơ mi, quần jean, sale…).\n"
                    + "CẤM câu máy móc kiểu 'Không tìm thấy sản phẩm khớp trên website'.\n"
                    + "JSON thuần: {\"reply\":\"...\"}\n";
            String user = buildCasualUserBlock(userMessage, request, body);
            AiPick pick = parseAiPick(openAIService.callGPT(system, user));
            return pick.reply;
        } catch (Exception e) {
            log.warn("Natural no-catalog reply skipped: {}", e.getMessage());
            if (isCasualSmallTalk(userMessage.toLowerCase(Locale.ROOT))) {
                return "Dạ trời nóng thật anh ạ. Anh có thể xem áo phông hoặc sơ mi vải mát bên em; "
                        + "nhắn em \"áo phông\" hoặc \"sơ mi\" em gửi mẫu cho anh nhé.";
            }
            return null;
        }
    }

    private String generateSocialReplyWithAi(IntentType type, String userMessage, StoreChatRequest request) {
        try {
            String system = "Bạn là nhân viên nữ tư vấn De Basé. Xưng em, gọi khách anh.\n"
                    + "Loại lượt: " + type + ". Trả lời ngắn, tự nhiên, không giống chatbot máy móc.\n"
                    + "JSON thuần: {\"reply\":\"...\"}\n";
            String user = buildCasualUserBlock(userMessage, request, null);
            return parseAiPick(openAIService.callGPT(system, user)).reply;
        } catch (Exception e) {
            log.warn("Social AI reply skipped: {}", e.getMessage());
            return null;
        }
    }

    private String buildCasualUserBlock(String userMessage, StoreChatRequest request, BodyProfile body) {
        StringBuilder sb = new StringBuilder();
        sb.append("Tin khách: ").append(userMessage).append("\n");
        if (body != null && body.complete()) {
            sb.append("Số đo: ").append(body.height).append("cm, ").append(body.weight).append("kg\n");
        }
        if (request != null && request.getConversationHistory() != null && !request.getConversationHistory().isEmpty()) {
            sb.append("HISTORY:\n");
            int start = Math.max(0, request.getConversationHistory().size() - 3);
            for (int i = start; i < request.getConversationHistory().size(); i++) {
                Map<String, String> turn = request.getConversationHistory().get(i);
                sb.append(turn.getOrDefault("role", "user")).append(": ")
                        .append(turn.getOrDefault("content", "")).append("\n");
            }
        }
        return sb.toString();
    }

    private boolean isSocialIntent(IntentType type) {
        return type == IntentType.GREETING || type == IntentType.THANKS
                || type == IntentType.HELP || type == IntentType.OUT_OF_SCOPE;
    }

    private IntentType detectSocialIntent(String lower, String raw) {
        if (looksLikeProductBrowse(lower)) {
            return null;
        }
        if (isMostlyGreeting(lower, raw)) {
            return IntentType.GREETING;
        }
        if (containsAny(lower, "cảm ơn", "cam on", "thanks", "thank you", "thank")) {
            return IntentType.THANKS;
        }
        if (containsAny(lower, "tư vấn gì", "tu van gi", "bạn tư vấn", "ban tu van", "có gì hay", "co gi hay",
                "hướng dẫn", "huong dan", "giúp gì", "giup gi")) {
            return IntentType.HELP;
        }
        if (isCasualSmallTalk(lower)) {
            return IntentType.OUT_OF_SCOPE;
        }
        if (containsAny(lower, "thời tiết", "thoi tiet", "bóng đá", "bong da", "chính trị", "chinh tri",
                "bitcoin", "chứng khoán", "chung khoan", "covid", "dịch bệnh")) {
            return IntentType.OUT_OF_SCOPE;
        }
        return null;
    }

    private boolean looksLikeProductBrowse(String lower) {
        if (detectProductType(lower) != null) {
            return true;
        }
        return containsAny(lower, "sale", "giảm giá", "giam gia", "new in", "hàng mới", "hang moi",
                "best seller", "jean", "kaki", "hoodie", "quần", "quan ", "áo ", "ao ");
    }

    private boolean isMostlyGreeting(String lower, String raw) {
        if (raw.length() > 60) {
            return false;
        }
        String stripped = lower.replaceAll("[^\\p{L}\\p{N}\\s]", " ").trim();
        stripped = stripped.replaceAll("\\b(xin|chào|cha o|hello|hi|hey|dạ|da|ạ|a)\\b", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return containsAny(lower, "xin chào", "xin chao", "hello", "hi ", " chào", "chào bạn", "chao ban")
                && stripped.length() <= 8;
    }

    private StoreChatResponse buildSocialResponse(IntentType type, BodyProfile body, String userMessage,
                                                  StoreChatRequest request) {
        String message = generateSocialReplyWithAi(type, userMessage, request);
        if (StringUtils.isBlank(message)) {
            message = socialFallbackText(type);
        }
        return textOnlyResponse(message, body);
    }

    private StoreChatResponse textOnlyResponse(String message, BodyProfile body) {
        return StoreChatResponse.builder()
                .message(message)
                .products(new ArrayList<>())
                .needBodyInfo(false)
                .similarSuggestion(false)
                .height(body.height)
                .weight(body.weight)
                .build();
    }

    private String socialFallbackText(IntentType type) {
        switch (type) {
            case GREETING:
                return "Chào anh ạ, em là tư vấn viên De Basé đây. Anh muốn xem áo, quần, giày hay món đang sale ạ?";
            case THANKS:
                return "Dạ không có gì ạ. Anh cần em gợi ý thêm món nào cứ nhắn em nhé.";
            case HELP:
                return "Em có thể gợi ý áo/quần/giày/phụ kiện, NEW IN, SALE, lọc ngân sách và tư vấn size khi anh chọn món ạ.";
            default:
                return "Em chỉ tư vấn thời trang nam trên De Basé thôi ạ. Anh muốn xem áo, quần hay món sale nào?";
        }
    }

    private IntentType mapOpeningToIntent(OpeningScope scope) {
        switch (scope) {
            case GREETING:
                return IntentType.GREETING;
            case THANKS:
                return IntentType.THANKS;
            case HELP:
                return IntentType.HELP;
            default:
                return IntentType.OUT_OF_SCOPE;
        }
    }

    private DialogueState loadDialogueState(HttpSession session, StoreChatRequest request) {
        List<Long> ids = new ArrayList<>();
        if (session != null) {
            Object fromSession = session.getAttribute(SESSION_LAST_SUGGESTED);
            if (fromSession instanceof List) {
                for (Object o : (List<?>) fromSession) {
                    if (o instanceof Number) {
                        ids.add(((Number) o).longValue());
                    }
                }
            }
        }
        if (request != null && request.getContextProductIds() != null) {
            for (Long id : request.getContextProductIds()) {
                if (id != null && !ids.contains(id)) {
                    ids.add(id);
                }
            }
        }
        Long focus = null;
        if (session != null) {
            Object focusObj = session.getAttribute(SESSION_FOCUS_PRODUCT);
            if (focusObj instanceof Number) {
                focus = ((Number) focusObj).longValue();
            }
        }
        List<Product> lastProducts = ids.isEmpty() ? new ArrayList<>() : loadProductsByIds(ids);
        return new DialogueState(ids, lastProducts, focus);
    }

    private List<Product> loadProductsByIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return new ArrayList<>();
        }
        List<Product> found = productRepository.findAllByIdIn(ids);
        Map<Long, Product> byId = found.stream()
                .collect(Collectors.toMap(Product::getId, p -> p, (a, b) -> a, LinkedHashMap::new));
        List<Product> ordered = new ArrayList<>();
        for (Long id : ids) {
            Product p = byId.get(id);
            if (p != null) {
                ordered.add(p);
            }
        }
        return ordered;
    }

    private TurnType resolveTurnType(String message, ChatIntent intent, BodyProfile body, DialogueState state) {
        String lower = message.toLowerCase(Locale.ROOT);
        boolean sizeAsk = isSizeIntent(lower);
        Long matchedId = matchProductInLastSuggested(message, state.lastProducts);
        Long focus = state.focusProductId != null ? state.focusProductId : matchedId;
        boolean mostlyMeasures = isMostlyBodyUpdate(message, body);

        if (mostlyMeasures && focus != null) {
            return TurnType.BODY_UPDATE;
        }
        if (sizeAsk && focus == null && matchedId == null) {
            return TurnType.SIZE_CLARIFY;
        }
        if (matchedId != null && sizeAsk) {
            return TurnType.SIZE_ON_PRODUCT;
        }
        if (matchedId != null && !sizeAsk) {
            return TurnType.REFINE;
        }
        if (sizeAsk && focus != null) {
            return TurnType.SIZE_ON_PRODUCT;
        }
        if (sizeAsk && !state.lastProducts.isEmpty() && matchedId == null) {
            return TurnType.SIZE_CLARIFY;
        }
        return TurnType.BROWSE;
    }

    private Long resolveFocusProductId(TurnType turnType, DialogueState state, String message) {
        Long matched = matchProductInLastSuggested(message, state.lastProducts);
        if (matched != null) {
            return matched;
        }
        if (turnType == TurnType.SIZE_ON_PRODUCT || turnType == TurnType.BODY_UPDATE) {
            return state.focusProductId;
        }
        return null;
    }

    private TurnCatalog resolveCatalogForTurn(TurnType turnType, ChatIntent intent, DialogueState state,
                                              Long focusProductId, String userMessage) {
        switch (turnType) {
            case SIZE_CLARIFY:
                return new TurnCatalog(QueryMode.EXACT, new ArrayList<>());
            case REFINE:
                return new TurnCatalog(QueryMode.EXACT, filterLastSuggestedByMessage(userMessage, state.lastProducts));
            case SIZE_ON_PRODUCT:
            case BODY_UPDATE:
                if (focusProductId == null) {
                    return new TurnCatalog(QueryMode.EXACT, new ArrayList<>());
                }
                Product focus = productRepository.findById(focusProductId).orElse(null);
                if (focus == null) {
                    return new TurnCatalog(QueryMode.EXACT, new ArrayList<>());
                }
                return new TurnCatalog(QueryMode.EXACT, Arrays.asList(focus));
            default:
                QueryResult queryResult = resolveProducts(intent);
                List<Product> products = applyMaxPriceFilter(queryResult.products, intent.maxPrice);
                return new TurnCatalog(queryResult.mode, products);
        }
    }

    private boolean isSizeIntent(String lower) {
        if (SIZE_PATTERN.matcher(lower).find()) {
            return true;
        }
        return containsAny(lower, "size", "cỡ", " co ", "mặc size", "mac size", "chốt size", "chot size",
                "tư vấn size", "tu van size", "hỏi size", "hoi size", "mặc m", "mac m");
    }

    private boolean isMostlyBodyUpdate(String message, BodyProfile body) {
        if (StringUtils.isBlank(message)) {
            return false;
        }
        BodyProfile probe = new BodyProfile();
        parseBodyFromMessage(message, probe);
        if (!has(probe.height) && !has(probe.weight)) {
            return false;
        }
        String stripped = message.toLowerCase(Locale.ROOT)
                .replaceAll("(?:cao|chiều cao|nặng|cân nặng|\\d{2,3}\\s*cm|\\d{2,3}\\s*kg|1\\s*[mM]\\s*\\d{1,2})", " ")
                .replaceAll("[^\\p{L}\\p{N}\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return stripped.length() <= 12;
    }

    private Long matchProductInLastSuggested(String message, List<Product> lastProducts) {
        if (lastProducts == null || lastProducts.isEmpty() || StringUtils.isBlank(message)) {
            return null;
        }
        String lower = message.toLowerCase(Locale.ROOT);
        Long bestId = null;
        int bestScore = 0;
        for (Product p : lastProducts) {
            if (p == null || StringUtils.isBlank(p.getName())) {
                continue;
            }
            String name = p.getName().toLowerCase(Locale.ROOT);
            if (name.length() >= 4 && lower.contains(name)) {
                if (name.length() > bestScore) {
                    bestScore = name.length();
                    bestId = p.getId();
                }
                continue;
            }
            for (String part : name.split("\\s+")) {
                if (part.length() >= 5 && lower.contains(part)) {
                    if (part.length() > bestScore) {
                        bestScore = part.length();
                        bestId = p.getId();
                    }
                }
            }
        }
        return bestId;
    }

    private List<Product> filterLastSuggestedByMessage(String message, List<Product> lastProducts) {
        if (lastProducts == null || lastProducts.isEmpty()) {
            return new ArrayList<>();
        }
        String lower = message.toLowerCase(Locale.ROOT);
        List<Product> matched = new ArrayList<>();
        for (Product p : lastProducts) {
            if (p == null || StringUtils.isBlank(p.getName())) {
                continue;
            }
            String name = p.getName().toLowerCase(Locale.ROOT);
            if (lower.contains(name)) {
                matched.add(p);
                continue;
            }
            for (String part : name.split("\\s+")) {
                if (part.length() >= 5 && lower.contains(part)) {
                    matched.add(p);
                    break;
                }
            }
        }
        return matched;
    }

    private List<Product> applyMaxPriceFilter(List<Product> products, Integer maxPriceVnd) {
        if (products == null || maxPriceVnd == null || maxPriceVnd <= 0) {
            return products != null ? products : new ArrayList<>();
        }
        return products.stream()
                .filter(p -> {
                    if (p.getFinalPrice() == null) {
                        return true;
                    }
                    return p.getFinalPrice().intValue() <= maxPriceVnd;
                })
                .collect(Collectors.toList());
    }

    private Integer parseMaxPriceVnd(String lower) {
        Matcher matcher = MAX_PRICE_PATTERN.matcher(lower);
        Integer best = null;
        while (matcher.find()) {
            Integer vnd = parseMoneyToken(matcher.group(1), matcher.group(2));
            if (vnd != null && vnd > 0 && (best == null || vnd < best)) {
                best = vnd;
            }
        }
        return best;
    }

    private Integer parseMoneyToken(String numberPart, String unitPart) {
        if (StringUtils.isBlank(numberPart)) {
            return null;
        }
        String digits = numberPart.replace(".", "").replace(",", "");
        if (!StringUtils.isNumeric(digits)) {
            return null;
        }
        long value = Long.parseLong(digits);
        String unit = unitPart == null ? "" : unitPart.toLowerCase(Locale.ROOT);
        if (unit.contains("tr") || unit.contains("triệu")) {
            value *= 1_000_000L;
        } else if (unit.contains("k") || unit.contains("ngh") || unit.contains("ngàn")) {
            value *= 1_000L;
        } else if (value < 1000) {
            value *= 1_000L;
        }
        if (value > Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        return (int) value;
    }

    private String sizeClarifyFallback(List<Product> lastSuggested, BodyProfile body) {
        StringBuilder sb = new StringBuilder("Anh cho em biết món anh muốn tư vấn size trong các mẫu vừa gửi");
        if (lastSuggested != null && !lastSuggested.isEmpty()) {
            sb.append(" (");
            sb.append(lastSuggested.stream().map(Product::getName).limit(3).collect(Collectors.joining(", ")));
            sb.append(")");
        }
        sb.append(", hoặc gõ tên sản phẩm giúp em.");
        if (!body.complete()) {
            sb.append(askBodyQuestion(body));
        }
        return sb.toString();
    }

    private void updateDialogueSession(HttpSession session, TurnType turnType, List<Product> ranked,
                                       Long focusProductId) {
        if (session == null) {
            return;
        }
        if (turnType == TurnType.BROWSE && ranked != null && !ranked.isEmpty()) {
            List<Long> ids = ranked.stream().map(Product::getId).collect(Collectors.toList());
            session.setAttribute(SESSION_LAST_SUGGESTED, ids);
            session.removeAttribute(SESSION_FOCUS_PRODUCT);
            return;
        }
        if (focusProductId != null && (turnType == TurnType.REFINE
                || turnType == TurnType.SIZE_ON_PRODUCT
                || turnType == TurnType.BODY_UPDATE)) {
            session.setAttribute(SESSION_FOCUS_PRODUCT, focusProductId);
        }
    }

    private String inferShopCategory(String lower) {
        if (containsAny(lower, "outwear", "khoác", "jacket", "áo khoác")) return "OUTWEAR";
        if (containsAny(lower, "bottom", "quần", "jean", "pants")) return "BOTTOM";
        if (containsAny(lower, "giày", "dép", "túi", "bag", "shoes", "sandal")) return "SHOES_BAG";
        if (containsAny(lower, "phụ kiện", "accessory")) return "ACC";
        // Chỉ map TOP khi KH nói danh mục chung, không nói loại món cụ thể
        if (containsAny(lower, " top", "danh mục top", "xem top") || lower.trim().equals("top") || lower.trim().equals("áo")) {
            return "TOP";
        }
        return null;
    }

    private static class AiPick {
        private String reply;
        private List<Long> productIds;
        private Map<Long, String> sizesByProductId;
    }

    private static class BodyProfile {
        private Integer height;
        private Integer weight;
        private String gender = "male";
        private String source = "none";

        boolean complete() {
            return height != null && height > 0 && weight != null && weight > 0;
        }
    }

    private BodyProfile resolveBodyProfile(StoreChatRequest request, HttpSession session, String message) {
        BodyProfile body = new BodyProfile();
        parseBodyFromMessage(message, body);
        if (request != null) {
            if (!has(body.height) && request.getHeight() != null && request.getHeight() > 0) {
                body.height = request.getHeight();
                body.source = "request";
            }
            if (!has(body.weight) && request.getWeight() != null && request.getWeight() > 0) {
                body.weight = request.getWeight();
                if ("none".equals(body.source)) body.source = "request";
            }
            if (StringUtils.isNotBlank(request.getGender())) {
                body.gender = request.getGender();
            }
        }
        if ((!has(body.height) || !has(body.weight)) && session != null) {
            UserLoginInfo loginInfo = (UserLoginInfo) session.getAttribute(BaseConst.USER_SESSION);
            if (loginInfo != null && loginInfo.getId() != null) {
                Account account = accountRepository.findFirstByIdAndDeletedIsFalse(loginInfo.getId());
                if (account != null) {
                    if (!has(body.height) && account.getHeight() != null && account.getHeight() > 0) {
                        body.height = account.getHeight();
                        body.source = "account";
                    }
                    if (!has(body.weight) && account.getWeight() != null && account.getWeight() > 0) {
                        body.weight = account.getWeight();
                        if (!"message".equals(body.source)) body.source = "account";
                    }
                }
            }
        }
        if (containsAny(message.toLowerCase(Locale.ROOT), "nữ", "chi", "chị")) {
            body.gender = "female";
        } else if (containsAny(message.toLowerCase(Locale.ROOT), "nam", "anh")) {
            body.gender = "male";
        }
        return body;
    }

    private void parseBodyFromMessage(String message, BodyProfile body) {
        if (StringUtils.isBlank(message)) {
            return;
        }
        Matcher meter = HEIGHT_METER.matcher(message);
        if (meter.find()) {
            int m = Integer.parseInt(meter.group(1));
            int cmPart = Integer.parseInt(meter.group(2));
            if (cmPart < 10) {
                cmPart = cmPart * 10;
            }
            int height = m * 100 + cmPart;
            if (height >= 120 && height <= 220) {
                body.height = height;
                body.source = "message";
            }
        }
        if (!has(body.height)) {
            Matcher h1 = HEIGHT_CM.matcher(message);
            Matcher h2 = HEIGHT_CM_PLAIN.matcher(message);
            String h = h1.find() ? h1.group(1) : (h2.find() ? h2.group(1) : null);
            if (h != null) {
                int height = Integer.parseInt(h);
                if (height >= 120 && height <= 220) {
                    body.height = height;
                    body.source = "message";
                }
            }
        }
        Matcher w = WEIGHT_KG.matcher(message);
        if (w.find()) {
            int weight = Integer.parseInt(w.group(1));
            if (weight >= 35 && weight <= 150) {
                body.weight = weight;
                if (!"message".equals(body.source)) body.source = "message";
            }
        }
    }

    private boolean has(Integer v) {
        return v != null && v > 0;
    }

    private String askBodyQuestion(BodyProfile body) {
        if (!has(body.height) && !has(body.weight)) {
            return " Bạn cho mình thêm chiều cao (cm) và cân nặng (kg) để tư vấn size theo bảng đo sản phẩm nhé. Ví dụ: cao 165cm nặng 55kg.";
        }
        if (!has(body.height)) {
            return " Mình đã có cân nặng " + body.weight + "kg. Bạn cho thêm chiều cao (cm) để chốt size giúp mình.";
        }
        return " Mình đã có chiều cao " + body.height + "cm. Bạn cho thêm cân nặng (kg) để chốt size giúp mình.";
    }

    private Map<Long, String> resolveRecommendedSizes(List<Product> products, AiPick pick, BodyProfile body) {
        Map<Long, String> result = new LinkedHashMap<>();
        if (products == null || !body.complete()) {
            return result;
        }
        for (Product product : products) {
            String fromAi = pick.sizesByProductId != null ? pick.sizesByProductId.get(product.getId()) : null;
            String size = normalizeAvailableSize(fromAi, product);
            if (StringUtils.isBlank(size)) {
                size = normalizeAvailableSize(chartSize(body), product);
            }
            if (StringUtils.isNotBlank(size)) {
                result.put(product.getId(), size);
            }
        }
        return result;
    }

    private String chartSize(BodyProfile body) {
        int weight = body.weight;
        if ("female".equalsIgnoreCase(body.gender)) {
            if (weight <= 47) return "S";
            if (weight <= 55) return "M";
            if (weight <= 62) return "L";
            return "XL";
        }
        if (weight <= 55) return "S";
        if (weight <= 65) return "M";
        if (weight <= 75) return "L";
        if (weight <= 85) return "XL";
        return "XXL";
    }

    private String normalizeAvailableSize(String raw, Product product) {
        if (StringUtils.isBlank(raw) || product == null || StringUtils.isBlank(product.getSizes())) {
            return null;
        }
        String want = raw.trim().toUpperCase(Locale.ROOT).replace("SIZE ", "");
        if ("2XL".equals(want)) want = "XXL";
        List<String> available = Arrays.stream(product.getSizes().split(","))
                .map(s -> s.trim().toUpperCase(Locale.ROOT))
                .filter(StringUtils::isNotBlank)
                .collect(Collectors.toList());
        if (available.contains(want)) {
            return want;
        }
        int idx = SIZE_ORDER.indexOf(want);
        if (idx < 0) {
            return null;
        }
        for (int delta = 0; delta < SIZE_ORDER.size(); delta++) {
            int down = idx - delta;
            int up = idx + delta;
            if (down >= 0 && available.contains(SIZE_ORDER.get(down))) return SIZE_ORDER.get(down);
            if (up < SIZE_ORDER.size() && available.contains(SIZE_ORDER.get(up))) return SIZE_ORDER.get(up);
        }
        return null;
    }

    private List<String> sortSizes(List<String> sizes) {
        if (sizes == null) {
            return new ArrayList<>();
        }
        List<String> copy = new ArrayList<>(sizes);
        copy.sort((a, b) -> {
            int ia = SIZE_ORDER.indexOf(a.trim().toUpperCase(Locale.ROOT));
            int ib = SIZE_ORDER.indexOf(b.trim().toUpperCase(Locale.ROOT));
            if (ia < 0) ia = 99;
            if (ib < 0) ib = 99;
            return Integer.compare(ia, ib);
        });
        return copy;
    }

    private String trimSizeChart(String html) {
        if (StringUtils.isBlank(html)) {
            return "(không có bảng đo)";
        }
        String cleaned = html.replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("<[^>]+>", " ")
                .replaceAll("&nbsp;", " ")
                .replaceAll("\\s+", " ")
                .trim();
        if (cleaned.length() > 700) {
            return cleaned.substring(0, 700);
        }
        return cleaned;
    }
}
