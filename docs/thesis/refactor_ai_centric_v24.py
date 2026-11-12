# -*- coding: utf-8 -*-
"""Rebuild detai-design-final.md as 4 AI-centric chapters (v2.4). Preserves base64 images."""
from __future__ import annotations

import re
from pathlib import Path

SRC = Path(__file__).resolve().parents[1] / "detai-design-final.md"
OUT = SRC


def extract_between(text: str, start_pat: str, end_pat: str) -> str:
    sm = re.search(start_pat, text, re.M)
    if not sm:
        raise ValueError(f"start not found: {start_pat}")
    em = re.search(end_pat, text[sm.end() :], re.M)
    if not em:
        return text[sm.start() :]
    return text[sm.start() : sm.end() + em.start()]


def extract_image_block(text: str, caption_contains: str) -> str:
    """Return caption line + blank lines + following ![](data:image...) line(s)."""
    idx = text.find(caption_contains)
    if idx < 0:
        raise ValueError(f"caption missing: {caption_contains}")
    line_start = text.rfind("\n", 0, idx) + 1
    rest = text[line_start:]
    lines = rest.split("\n")
    out = [lines[0]]
    i = 1
    saw_image = False
    while i < len(lines):
        ln = lines[i]
        if ln.startswith("![](data:image"):
            out.append(ln)
            saw_image = True
            i += 1
            # consecutive image/caption-part lines
            continue
        if ln.startswith("_Hình") or ln.startswith("_Hinh"):
            out.append(ln)
            i += 1
            continue
        if ln.strip() == "":
            if not saw_image:
                out.append(ln)  # blank before image
                i += 1
                continue
            break
        if ln.startswith("#") or (ln.startswith("**_") and saw_image):
            break
        if saw_image:
            break
        i += 1
    if not saw_image:
        raise ValueError(f"no image after caption: {caption_contains}")
    return "\n".join(out)


def main() -> None:
    text = SRC.read_text(encoding="utf-8")

    # Cover: from start through student table, before MUC LUC
    cover_end = text.find("**MỤC LỤC**")
    cover = text[:cover_end]
    cover = cover.replace("| Phiên bản            | 2.3                                |",
                          "| Phiên bản            | 2.4                                |")

    # Extract preserved image blocks
    img_2_1 = extract_image_block(text, "**_Hình 2.1 — Luồng Structured RAG")
    # Hình 5.2 main + 3 parts
    img_5_1 = extract_image_block(text, "**_Hình 5.1 — Quy trình phân loại TurnType")
    img_5_2_main = extract_image_block(text, "**_Hình 5.2 — Quy trình lắp ráp và gọi Prompt (BPMN-style)_**")
    img_5_2_p1 = extract_image_block(text, "_Hình 5.2 — Quy trình lắp ráp và gọi Prompt (phần 1/3)_")
    img_5_2_p2 = extract_image_block(text, "_Hình 5.2 — Quy trình lắp ráp và gọi Prompt (phần 2/3)_")
    # phần 3/3: caption after last image in source — keep caption only
    img_5_2_p3 = "_Hình 3.2 — Quy trình lắp ráp và gọi Prompt (phần 3/3)_"
    img_5_3 = extract_image_block(text, "**_Hình 5.3 — Cấu trúc gói Prompt")

    # Extract appendix as-is from PHỤ LỤC
    app_start = text.find("# **PHỤ LỤC**")
    appendix = text[app_start:]
    # Update appendix D reference from 5.6 to 3.7
    appendix = appendix.replace("tham chiếu mục 5.6", "tham chiếu mục 3.7")
    appendix = appendix.replace("mục 5.6", "mục 3.7")
    appendix = appendix.replace("Bảng 5.4", "Bảng 3.7")
    appendix = appendix.replace("Bảng 5.5", "Bảng 3.8")
    appendix = appendix.replace("Bảng 5.6", "Bảng 3.9")

    # Tables from old Ch2 that we keep (slice carefully)
    # Bảng 2.3 block
    t_2_3 = extract_between(
        text,
        r"\*\*_Bảng 2\.3 — So sánh có RAG và không RAG",
        r"\*\*Kết luận thiết kế:\*\*",
    )
    conclusion_rag = (
        "**Kết luận thiết kế:** MVP chọn **Structured RAG** vì catalog PostgreSQL là nguồn sự thật; "
        "LLM chỉ **Generate** và **rankWithinCatalog** trên tập đã lọc.\n"
    )

    t_2_4 = extract_between(
        text,
        r"\*\*_Bảng 2\.4 — Khảo sát hành vi chat",
        r"### \*\*2\.3\.5",
    )

    t_2_5 = extract_between(
        text,
        r"\*\*_Bảng 2\.5 — Nguyên nhân áp dụng RAG",
        r"\*\*_Hình 2\.2",
    )

    # Mermaid 2.2
    m_2_2 = extract_between(
        text,
        r"\*\*_Hình 2\.2 — Luồng tổng hợp",
        r"## \*\*2\.4\. Ánh xạ RAG",
    )

    t_2_1 = extract_between(
        text,
        r"\*\*_Bảng 2\.1 — Ánh xạ các bước RAG",
        r"\*\*_Hình 2\.1",
    )

    t_2_2_model = extract_between(
        text,
        r"\*\*_Bảng 2\.2 — So sánh model API OpenAI",
        r"\*\*Lý do chọn gpt-4o-mini:\*\*",
    )
    ly_do_mini = (
        "**Lý do chọn gpt-4o-mini:** (1) đủ chất lượng tiếng Việt + JSON `reply/productIds/sizes`; "
        "(2) catalog đã lọc nên không cần model suy luận toàn cửa hàng; (3) chi phí/lượt thấp (Bảng 2.6).\n"
    )

    t_2_6 = extract_between(
        text,
        r"\*\*_Bảng 2\.6 — Ước tính chi phí một lượt Store Chat_*\*",
        r"Cách dùng khi vận hành:",
    )
    van_hanh = extract_between(
        text,
        r"Cách dùng khi vận hành:",
        r"# \*\*CHƯƠNG 3",
    )

    # Retriever types from 2.3.1
    retriever_types = extract_between(
        text,
        r"### \*\*2\.3\.1\. Các loại retriever\*\*",
        r"### \*\*2\.3\.2",
    )
    naive_adv = extract_between(
        text,
        r"### \*\*2\.3\.2\. Naive RAG, Advanced RAG và Structured RAG\*\*",
        r"### \*\*2\.3\.3",
    )

    # Bảng 1.1
    t_1_1 = extract_between(
        text,
        r"\*\*_Bảng 1\.1 — Đóng góp chính",
        r"Nội dung từng mã nằm ở Bảng 3\.2",
    )

    # FN / BR tables
    t_3_1 = extract_between(
        text,
        r"\*\*_Bảng 3\.1 — Yêu cầu chức năng trọng tâm AI_*\*",
        r"## \*\*3\.3\. Quy tắc nghiệp vụ AI\*\*",
    )
    t_3_2 = extract_between(
        text,
        r"\*\*_Bảng 3\.2 — Quy tắc nghiệp vụ AI_*\*",
        r"## \*\*3\.4\. Use Case UC-05",
    )

    # Channel compare 5.1
    t_5_1 = extract_between(
        text,
        r"\*\*_Bảng 5\.1 — So sánh hai kênh tư vấn AI_*\*",
        r"## \*\*5\.2\. Giao diện Store Chat\*\*",
    )
    t_5_1 = t_5_1.replace("Bảng 5.1", "Bảng 3.4")

    # Opening + intent from 5.3
    intent_block = extract_between(
        text,
        r"## \*\*5\.3\. Intent hội thoại và intent sản phẩm\*\*",
        r"## \*\*5\.4\. TurnType",
    )
    intent_block = intent_block.replace("## **5.3.", "## **3.4.")
    intent_block = intent_block.replace("### **5.3.1.", "### **3.4.1.")

    # TurnType table 5.3
    t_turn = extract_between(
        text,
        r"\*\*_Bảng 5\.3 — TurnType và hành vi Store Chat_*\*",
        r"\*\*_Hình 5\.1",
    )
    t_turn = t_turn.replace("Bảng 5.3", "Bảng 3.5")

    session_note = (
        "**Trạng thái phiên (Business Data):** `storeChat.lastSuggestedIds`, `storeChat.focusProductId` "
        "(đồng bộ FE qua `contextProductIds`).\n"
    )

    # Retriever 5.5
    retriever_5 = extract_between(
        text,
        r"## \*\*5\.5\. Truy vấn exact / similar",
        r"## \*\*5\.6\. Đặc tả nghiệp vụ",
    )
    retriever_5 = retriever_5.replace("## **5.5.", "## **3.6.")

    # Prompt tables 5.4 5.5 5.6
    t_54 = extract_between(
        text,
        r"\*\*_Bảng 5\.4 — Ma trận quyết định TurnType",
        r"### \*\*5\.6\.7",
    )
    # This may include too much - truncate at 5.6.7 dictionary header area
    # Actually extract_between to 5.6.7 - good. Rename tables.
    t_54 = t_54.replace("Bảng 5.4", "Bảng 3.7")

    t_55 = extract_between(
        text,
        r"\*\*_Bảng 5\.5 — Từ điển dữ liệu khối User Prompt_*\*",
        r"### \*\*5\.6\.8",
    )
    t_55 = t_55.replace("Bảng 5.5", "Bảng 3.8")

    t_56 = extract_between(
        text,
        r"\*\*_Bảng 5\.6 — Quy tắc nghiệp vụ gắn với từng gói prompt_*\*",
        r"### \*\*5\.6\.9",
    )
    t_56 = t_56.replace("Bảng 5.6", "Bảng 3.9")

    # API 5.2
    t_api = extract_between(
        text,
        r"\*\*_Bảng 5\.2 — Hợp đồng API Store Chat_*\*",
        r"## \*\*5\.10\. Kết nối giỏ hàng",
    )
    t_api = t_api.replace("Bảng 5.2", "Bảng 3.11")

    # TC matrix 6.1
    t_61 = extract_between(
        text,
        r"\*\*_Bảng 6\.1 — Ma trận kiểm thử AI_*\*",
        r"## \*\*6\.3\. Kịch bản trọng điểm\*\*",
    )
    t_61 = t_61.replace("Bảng 6.1", "Bảng 4.1")

    t_62 = extract_between(
        text,
        r"\*\*_Bảng 6\.2 — Script demo 10 phút_*\*",
        r"## \*\*6\.5\. Dữ liệu kiểm thử tối thiểu\*\*",
    )
    t_62 = t_62.replace("Bảng 6.2", "Bảng 4.3")

    hoan_thanh = extract_between(
        text,
        r"## \*\*7\.4\. Công việc đã hoàn thành theo yêu cầu môn học\*\*",
        r"# \*\*PHỤ LỤC\*\*",
    )
    hoan_thanh = hoan_thanh.replace("## **7.4.", "## **4.5.1.")

    # Build document
    parts: list[str] = []
    parts.append(cover.rstrip() + "\n\n")

    parts.append(
        """**MỤC LỤC**

**CHƯƠNG 1. MỞ ĐẦU VÀ BỐI CẢNH AI**

1.1. Vai trò AI trong đề tài

1.2. Bối cảnh De Basé

1.3. Mục tiêu, phạm vi và phương pháp

1.4. Đóng góp chính

**CHƯƠNG 2. RAG, LLM, MODEL, TOKEN VÀ CONTEXT**

2.1. Chatbot thương mại và vai trò LLM

2.2. Các dạng RAG

2.3. So sánh LLM-only và Structured RAG

2.4. Khảo sát kịch bản chat (có / không RAG)

2.5. Nguyên nhân chọn Structured RAG

2.6. Ánh xạ RAG sang De Basé

2.7. Hướng Hybrid RAG (LATER)

2.8. Model, token và chi phí

2.9. Context, số call LLM và so sánh kênh AI

**CHƯƠNG 3. YÊU CẦU VÀ HIỆN THỰC PROMPT / RAG**

3.1. Yêu cầu chức năng và quy tắc nghiệp vụ AI

3.2. Use Case tóm tắt

3.3. Hai kênh tư vấn AI

3.4. Intent và Opening Router

3.5. TurnType (BR-15)

3.6. Retriever exact / similar

3.7. Cấu trúc và luồng Prompt

3.8. TurnType × slot context

3.9. Hợp đồng API Store Chat

3.10. So sánh prompt size (Store vs PDP)

**CHƯƠNG 4. KIỂM THỬ, ĐÁNH GIÁ VÀ KẾT LUẬN**

4.1. Ma trận kiểm thử AI

4.2. TC × lớp AI

4.3. Script demo

4.4. Rủi ro AI

4.5. Kết luận và hạn chế

**PHỤ LỤC**

"""
    )

    # DANH MỤC THUẬT NGỮ (compact)
    parts.append(
        """**DANH MỤC THUẬT NGỮ**

| **Từ** | **Chú thích** | **Tiếng Anh** |
| ------ | ------------- | ------------- |
| AI | Lớp viết lời tư vấn, không tự bịa hàng | Artificial Intelligence |
| LLM | Mô hình ngôn ngữ lớn | Large Language Model |
| LLM-only | Chỉ gọi model, không retrieve catalog trước | LLM-only |
| Token | Đơn vị chữ model đọc/viết; đơn giá / 1 triệu token | Token |
| Context | Câu khách + history + số đo + focus + catalog đã lọc | Context |
| Prompt | Gói system + user gửi model | Prompt |
| RAG | Lấy hàng thật rồi mới viết câu | Retrieval-Augmented Generation |
| Catalog | Danh mục SP thật sau lọc | Catalog |
| Grounding | Chỉ giữ productId thuộc catalog lượt đó | Grounding |
| Opening Router | LLM JSON phân scope tin đầu (chưa context) | Opening Router |
| Turn / TurnType | Loại lượt hội thoại (BROWSE, SIZE_CLARIFY…) | Turn |
| Fallback | Câu/list dự phòng khi API/JSON lỗi | Fallback |
| BR / FN / UC / TC | Quy tắc / chức năng / use case / test case | — |

**DANH MỤC BẢNG**

| **Số bảng** | **Tên bảng** |
| ----------- | ------------ |
| Bảng 1.1 | Đóng góp chính chức năng AI |
| Bảng 1.2 | Phạm vi nghiên cứu AI |
| Bảng 2.1 | Ánh xạ các bước RAG sang De Basé |
| Bảng 2.2 | So sánh model API OpenAI |
| Bảng 2.3 | So sánh LLM-only và Structured RAG |
| Bảng 2.4 | Khảo sát kịch bản chat — có / không RAG |
| Bảng 2.5 | Nguyên nhân áp dụng RAG |
| Bảng 2.6 | Ước tính chi phí token một lượt |
| Bảng 2.7 | Phân bổ context / token (BROWSE) |
| Bảng 2.8 | Thành phần AI theo kênh |
| Bảng 2.9 | Số lần gọi LLM theo TurnType / tin mở |
| Bảng 3.1 | Yêu cầu chức năng trọng tâm AI |
| Bảng 3.2 | Quy tắc nghiệp vụ AI |
| Bảng 3.3 | Use Case tóm tắt UC-05 / UC-06 |
| Bảng 3.4 | So sánh hai kênh tư vấn AI |
| Bảng 3.5 | TurnType và hành vi Store Chat |
| Bảng 3.6 | Quy trình lắp ráp Prompt (bước) |
| Bảng 3.7 | Ma trận TurnType → gói prompt |
| Bảng 3.8 | Từ điển slot User Prompt |
| Bảng 3.9 | Quy tắc nghiệp vụ theo gói prompt |
| Bảng 3.10 | TurnType × slot context |
| Bảng 3.11 | Hợp đồng API Store Chat |
| Bảng 3.12 | So sánh prompt size Store vs PDP |
| Bảng 4.1 | Ma trận kiểm thử AI |
| Bảng 4.2 | TC × lớp AI |
| Bảng 4.3 | Script demo 10 phút |

**DANH MỤC HÌNH**

| **Số hình** | **Tên hình** |
| ----------- | ------------ |
| Hình 2.1 | Luồng Structured RAG (Store Chat) |
| Hình 2.2 | Luồng tổng hợp NLU + RAG + Opening Router |
| Hình 3.1 | Quy trình phân loại TurnType |
| Hình 3.2 | Quy trình lắp ráp và gọi Prompt |
| Hình 3.3 | Cấu trúc gói Prompt (System + User) |

"""
    )

    # ===== CHƯƠNG 1 =====
    parts.append(
        """# **CHƯƠNG 1. MỞ ĐẦU VÀ BỐI CẢNH AI**

## **1.1. Vai trò AI trong đề tài**

AI nhận câu khách và viết lời tư vấn kèm thẻ sản phẩm. **Retriever** (PostgreSQL) lọc catalog trước; **LLM** chỉ xếp hạng và viết trên tập đã lọc — không **LLM-only**. So sánh chi tiết: **Bảng 2.3**. Stack kỹ thuật (RAG, model, token, context): **Chương 2**.

## **1.2. Bối cảnh De Basé**

Website De Basé (<https://debase.vn>) đã có danh mục, PDP, giỏ và thanh toán. Ba khó khăn còn lại gắn AI:

1. Nhóm TOP gồm nhiều loại món — khách khó lọc đúng bằng menu.
2. Ngân sách bằng câu nói ("áo dưới 400k") chưa có filter hội thoại.
3. Chọn size thiếu đối chiếu bảng đo của món.

## **1.3. Mục tiêu, phạm vi và phương pháp**

**Mục tiêu:** Structured RAG + TurnType + prompt theo lượt; Size Advice PDP; nối thẻ chat → PDP/giỏ; bộ TC chấp nhận.

**_Bảng 1.2 — Phạm vi nghiên cứu AI_**

| **Trong phạm vi** | **Ngoài phạm vi** |
| ----------------- | ----------------- |
| Store Chat `POST /api/store-chat`, Opening Router, TurnType | VietQR, Pancake POS sâu |
| Size Advice `/api/size-advice` | Admin toàn phần |
| Retriever exact/similar, maxPrice, grounding | Mobile native |
| Prompt packages, token/cost model | Vector DB / Hybrid RAG (mục 2.7) |

**Phương pháp:** khảo sát storefront → UC/BR → thiết kế RAG + prompt → Spring Boot + OpenAI → TC chấp nhận.

## **1.4. Đóng góp chính**

"""
    )
    parts.append(t_1_1.rstrip() + "\n\nNội dung từng mã: **Bảng 3.2**.\n\n")
    parts.append(
        "Báo cáo gồm bốn chương: bối cảnh AI; RAG/LLM/token; hiện thực prompt; kiểm thử và kết luận. "
        "Thông tin sinh viên chỉ ở bìa.\n\n"
    )

    # ===== CHƯƠNG 2 =====
    parts.append(
        """# **CHƯƠNG 2. RAG, LLM, MODEL, TOKEN VÀ CONTEXT**

## **2.1. Chatbot thương mại và vai trò LLM**

Chatbot bán hàng khác FAQ: chỉ đề xuất SP trong cửa hàng; tôn trọng sale/ngân sách; hỗ trợ biến thể; giọng tư vấn viên. **LLM** (OpenAI Chat Completions) viết tiếng Việt và xếp hạng trong tập đã retrieve — không thay retriever.

**Hạ tầng:** Spring Boot + PostgreSQL + OpenAI API (`openai.model`, `OPENAI_API_KEY`).

## **2.2. Các dạng RAG**

**RAG** = Retrieve → Augment → Generate; **Grounding** loại `productId` ngoài catalog.

"""
    )
    parts.append(retriever_types.rstrip() + "\n\n")
    parts.append(naive_adv.rstrip() + "\n\n")

    parts.append("## **2.3. So sánh LLM-only và Structured RAG**\n\n")
    parts.append(t_2_3.rstrip() + "\n\n" + conclusion_rag + "\n")

    parts.append("## **2.4. Khảo sát kịch bản chat (có / không RAG)**\n\n")
    parts.append(t_2_4.rstrip() + "\n\n")

    parts.append("## **2.5. Nguyên nhân chọn Structured RAG**\n\n")
    parts.append(t_2_5.rstrip() + "\n\n")
    parts.append(m_2_2.rstrip() + "\n\n")

    parts.append("## **2.6. Ánh xạ RAG sang De Basé**\n\n")
    parts.append(t_2_1.rstrip() + "\n\n")
    parts.append(img_2_1.rstrip() + "\n\n")
    parts.append(
        "**Phạm vi MVP:** Structured / Catalog-grounded RAG. Chưa có pgvector / embedding search.\n\n"
    )

    parts.append(
        """## **2.7. Hướng Hybrid RAG (LATER — chưa hiện thực)**

Kết hợp filter SQL với embedding trên tên/mô tả rồi re-rank trước prompt. **Chưa hiện thực** trong đồ án.

## **2.8. Model, token và chi phí**

Store Chat và Size Advice dùng chung Chat Completions. Model: **`gpt-4o-mini`** (`openai.model`). Đổi model không đổi TurnType/retriever/schema JSON. **max-tokens = 800**, timeout ≈ 30s; input thường 400–800 token.

"""
    )
    parts.append(t_2_2_model.rstrip() + "\n\n" + ly_do_mini + "\n")
    parts.append(t_2_6.rstrip() + "\n\n")
    parts.append(van_hanh.rstrip() + "\n\n")

    parts.append(
        """## **2.9. Context, số call LLM và so sánh kênh AI**

**_Bảng 2.7 — Phân bổ context / token ước tính (một lượt BROWSE)_**

_Tổng mục tiêu ~600 token input (khớp Bảng 2.6)._

| **Thành phần** | **Token (ước lượng)** | **Ghi chú** |
| -------------- | --------------------- | ----------- |
| System persona + JSON schema | 80–120 | Dùng chung mọi turn |
| Turn rules (BROWSE / SIZE…) | 40–80 | Theo TurnType |
| CATALOG (≤6 SP: id, tên, giá, sizes) | 200–350 | Nguồn grounding |
| BẢNG ĐO (description_size rút gọn) | 50–150 | Size turns nặng hơn |
| HISTORY (tối đa 4 lượt) | 40–100 | Context hội thoại |
| Câu khách + slots (intent, maxPrice…) | 20–60 | Query hiện tại |
| LAST_SUGGESTED (tin tiếp, không BROWSE mới) | 0–40 | Tham chiếu, không copy thành catalog |

**_Bảng 2.8 — So sánh thành phần AI theo kênh_**

| **Thành phần** | **Store Chat** | **Size Advice (PDP)** | **Khác biệt** |
| -------------- | -------------- | --------------------- | ------------- |
| NLU / rule classify | Có (SALE, loại món, maxPrice) | Form số đo + productId cố định | Store rộng hơn |
| Opening Router | Có (tin mở) | Không | +1 call LLM tin mở |
| Retriever SQL | Exact / similar / SALE / maxPrice | 1 SP từ PDP | Catalog hẹp vs rộng |
| Augment TurnType | BROWSE…BODY_UPDATE | Prompt gọn 1 SP | Token Store lớn hơn |
| LLM call(s) | 1 hoặc 2 (Bảng 2.9) | 1 | — |
| Grounding | `rankWithinCatalog` | Size ∈ `sizes` SP | — |
| Fallback | Template + list DB | Template size | NFR-01 |

**_Bảng 2.9 — Số lần gọi LLM theo TurnType / tin mở_**

| **Tình huống** | **Call LLM** | **Ghi chú** |
| -------------- | ------------ | ----------- |
| Tin mở CASUAL / GREETING / HELP / OFF_TOPIC | 1 | Chỉ Opening Router (reply) |
| Tin mở PRODUCT → BROWSE | 2 | Router + generate |
| BROWSE / REFINE / SIZE_ON / BODY (đã có context) | 1 | Không router |
| SIZE_CLARIFY | 1 | Catalog empty; ép `productIds=[]` |
| API lỗi | 0 (+ fallback) | Không phụ thuộc model |

"""
    )

    # ===== CHƯƠNG 3 =====
    parts.append(
        """# **CHƯƠNG 3. YÊU CẦU VÀ HIỆN THỰC PROMPT / RAG**

## **3.1. Yêu cầu chức năng và quy tắc nghiệp vụ AI**

"""
    )
    parts.append(t_3_1.rstrip() + "\n\n")
    parts.append(t_3_2.rstrip() + "\n\n")

    parts.append(
        """## **3.2. Use Case tóm tắt**

**_Bảng 3.3 — Use Case tóm tắt UC-05 / UC-06_**

| **UC** | **Điểm vào** | **Luồng chính (rút gọn)** | **Đầu ra AI** |
| ------ | ------------ | ------------------------- | ------------- |
| UC-05 Size Advice | PDP có productId | Form số đo → LLM + bảng đo → validate size/backup | Size + lý do + backup |
| UC-06 Store Chat | Widget toàn site | Opening Router (nếu tin mở) → classify → TurnType → retrieve → prompt → LLM → grounding → session | `message` + `products[]` |

## **3.3. Hai kênh tư vấn AI**

"""
    )
    parts.append(t_5_1.rstrip() + "\n\n")
    parts.append(
        "FE Store Chat gửi `message`, `height`/`weight`, `conversationHistory`, **`contextProductIds`** "
        "(ids thẻ vừa nhận) — đồng bộ context (BR-15).\n\n"
    )

    parts.append(intent_block.rstrip() + "\n\n")

    parts.append("## **3.5. TurnType — hội thoại có ngữ cảnh (BR-15)**\n\n")
    parts.append(
        "Sau classify (và sau Opening Router nếu tin mở PRODUCT), backend suy ra **TurnType**:\n\n"
    )
    parts.append(t_turn.rstrip() + "\n\n")
    # Rename Hình 5.1 -> 3.1 in caption
    parts.append(img_5_1.replace("Hình 5.1", "Hình 3.1").rstrip() + "\n\n")
    parts.append(session_note + "\n")

    parts.append(retriever_5.rstrip() + "\n\n")

    parts.append(
        """## **3.7. Cấu trúc và luồng Prompt**

**_Bảng 3.6 — Quy trình lắp ráp và gọi Prompt_**

| **Bước** | **Nội dung** |
| -------- | ------------ |
| 0 | Opening Router nếu chưa có ngữ cảnh (mục 3.4.1) |
| 1 | Xác định TurnType (Hình 3.1) |
| 2 | Phạm vi catalog (browse / hẹp / empty / 1 SP) |
| 3 | Nạp context: LAST_SUGGESTED, HISTORY≤4, số đo, maxPrice, focus |
| 4 | Lắp system (persona + quy tắc turn) + user (slot Bảng 3.8) |
| 5 | Gọi LLM → parse JSON → grounding |
| 6 | Cập nhật session |
| 7 | Ngoại lệ: fallback theo turn (EX-01…04) |

"""
    )
    parts.append(img_5_2_main.replace("Hình 5.2", "Hình 3.2").rstrip() + "\n\n")
    parts.append(img_5_2_p1.replace("Hình 5.2", "Hình 3.2").rstrip() + "\n\n")
    parts.append(img_5_2_p2.replace("Hình 5.2", "Hình 3.2").rstrip() + "\n\n")
    parts.append(img_5_2_p3.replace("Hình 5.2", "Hình 3.2").rstrip() + "\n\n")
    parts.append(img_5_3.replace("Hình 5.3", "Hình 3.3").rstrip() + "\n\n")

    parts.append(t_54.rstrip() + "\n\n")
    parts.append(t_55.rstrip() + "\n\n")
    parts.append(t_56.rstrip() + "\n\n")

    parts.append(
        """## **3.8. TurnType × slot context**

**_Bảng 3.10 — TurnType × slot context (bắt buộc)_**

| **TurnType** | **CATALOG** | **LAST_SUGGESTED** | **HISTORY** | **focusProductId** |
| ------------ | ----------- | ------------------ | ----------- | ------------------ |
| BROWSE | Đầy (đã lọc) | Không copy thành catalog mới | ≤4 | Xóa sau lượt |
| SIZE_CLARIFY | Empty (ép `[]`) | Có (tham chiếu) | ≤4 | Không |
| REFINE | Hẹp (khớp tên) | Có | ≤4 | Có thể set |
| SIZE_ON_PRODUCT | 1 SP | Có | ≤4 | Có |
| BODY_UPDATE | 1 SP | Có | ≤4 | Có |

## **3.9. Hợp đồng API Store Chat**

**Đường dẫn:** `POST /api/store-chat`

"""
    )
    parts.append(t_api.rstrip() + "\n\n")

    parts.append(
        """## **3.10. So sánh prompt size (Store vs PDP)

**_Bảng 3.12 — So sánh prompt SIZE_ON (Store) và Size Advice (PDP)_**

| **Tiêu chí** | **Store — SIZE_ON / BODY_UPDATE** | **Size Advice PDP** |
| ------------ | ----------------------------------- | ------------------- |
| Catalog | 1 SP focus từ session / tên | 1 `productId` từ URL |
| Persona | Em/anh tư vấn viên De Basé | Cùng họ persona |
| Input số đo | Parse câu + request + account | Form + account |
| JSON | `reply`, `productIds`, `sizes` | Size + backup + lý do |
| Backup size | Theo S→M→L→XL→XXL ≥ đề xuất | Cùng quy tắc (BR-10) |
| Call LLM | 1 (đã có context) | 1 |

Chi tiết khung câu lệnh: **Phụ lục D**.

"""
    )

    # ===== CHƯƠNG 4 =====
    parts.append(
        """# **CHƯƠNG 4. KIỂM THỬ, ĐÁNH GIÁ VÀ KẾT LUẬN**

## **4.1. Ma trận kiểm thử AI**

Kiểm thử chấp nhận theo kịch bản; mỗi TC ánh xạ BR/UC.

"""
    )
    parts.append(t_61.rstrip() + "\n\n")

    parts.append(
        """## **4.2. TC × lớp AI**

**_Bảng 4.2 — Ánh xạ TC tới lớp AI_**

| **TC** | **Router** | **Retriever** | **LLM** | **Grounding** | **Fallback** |
| ------ | ---------- | ------------- | ------- | ------------- | ------------ |
| TC-08 Sale | | ● | ● | ● | |
| TC-11 Exact áo phông | | ● | ● | ● | |
| TC-13 Similar | | ● | ● | ● | |
| TC-18 maxPrice | | ● | ● | ● | |
| TC-19 API lỗi | | ● | | | ● |
| TC-20 Chào | ● | | ● | | ● |
| TC-21 SIZE_CLARIFY | | | ● | ● (`[]`) | |
| TC-22 REFINE | | ● | ● | ● | |
| TC-23 BODY_UPDATE | | ● | ● | ● | |
| TC-25 Trời nóng (tin mở) | ● | | ● | | ● |

_Ví dụ TC-21:_ sau list áo phông → "tư vấn size" → không lặp list; hỏi chọn món + số đo.

## **4.3. Script demo**

"""
    )
    parts.append(t_62.rstrip() + "\n\n")

    parts.append(
        """## **4.4. Rủi ro AI**

| **Rủi ro** | **Biện pháp** |
| ---------- | ------------- |
| Hết hạn mức / auth OpenAI | Fallback DB + template (TC-19) |
| JSON không parse | Fallback theo turn |
| Tên SP không chuẩn | matchTokens / chuẩn hóa tên |
| Lộ API key | Env `OPENAI_API_KEY`; không commit |

## **4.5. Kết luận và hạn chế**

Đề tài đã: (1) Structured RAG trên catalog De Basé; (2) TurnType + prompt tách lượt; (3) Opening Router tin mở; (4) Size Advice + size trong chat; (5) bộ TC-08…TC-25 và bảng so sánh model/token (Ch2).

**Hạn chế:** chưa embedding; session mất thì mất focus; phụ thuộc OpenAI; tin mở có thể 2 call LLM; chưa tách model theo độ khó turn.

"""
    )
    parts.append(hoan_thanh.rstrip() + "\n\n")

    parts.append(appendix.rstrip() + "\n")

    out = "\n".join(parts) if False else "".join(parts)
    # cleanup excessive blank lines
    out = re.sub(r"\n{4,}", "\n\n\n", out)
    OUT.write_text(out, encoding="utf-8")
    print(f"Wrote {OUT} bytes={OUT.stat().st_size} lines≈{out.count(chr(10))+1}")


if __name__ == "__main__":
    main()
