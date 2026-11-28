/**
 * Cập nhật số lượng giỏ trên header (desktop + mobile).
 * Gọi sau khi giỏ thay đổi (API giỏ) hoặc đặt hàng thành công — HTML server render không tự đổi khi AJAX.
 */
function updateHeaderBagCount(count) {
	var total = parseInt(count, 10);
	if (isNaN(total) || total < 0) {
		total = 0;
	}
	[document.getElementById('bag-count'), document.getElementById('bag-count-mobile')].forEach(function (badge) {
		if (!badge) {
			return;
		}
		badge.textContent = total;
		badge.classList.toggle('is-empty', total === 0);
	});
}

$(function(){
	//gNav
	$("body").on("click", ".btn-menu", function(){
		$(".hamber-menu").addClass("hamber-menu--show");
	});
	$("body").on("click", ".item-toggle .btn--close-nav", function(){
		$(".hamber-menu").removeClass("hamber-menu--show");
		$(".navigation-sub").slideUp();
		$(".navigation > li > a").removeClass("active");
	});
	//
	$("body").on("click", ".navigation > li > a", function(){
		if($(this).hasClass("active")){
			$(this).removeClass("active");
			$(this).removeClass("active").siblings(".navigation-sub").slideUp();
		}
		else {
			$(this).addClass("active").siblings(".navigation-sub").slideDown();
		}
	});

});