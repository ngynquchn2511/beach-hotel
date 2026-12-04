package com.hotel.service;

import org.junit.jupiter.api.Test;

import static com.hotel.service.SpamTextFilter.Verdict.GIBBERISH;
import static com.hotel.service.SpamTextFilter.Verdict.LINK;
import static com.hotel.service.SpamTextFilter.Verdict.OK;
import static com.hotel.service.SpamTextFilter.Verdict.REPEATED;
import static org.assertj.core.api.Assertions.assertThat;

class SpamTextFilterTest {

    @Test
    void realReviewsPass() {
        assertThat(SpamTextFilter.check("Phòng sạch, view biển đẹp, lễ tân nhiệt tình. Sẽ quay lại!")).isEqualTo(OK);
        assertThat(SpamTextFilter.check("Tốt")).isEqualTo(OK);
        assertThat(SpamTextFilter.check("Ok")).isEqualTo(OK);
        assertThat(SpamTextFilter.check("")).isEqualTo(OK);
        assertThat(SpamTextFilter.check(null)).isEqualTo(OK);
        // So tien, ngay thang khong bi coi la so dien thoai
        assertThat(SpamTextFilter.check("Combo 2 đêm giá 3.500.000đ, ở từ 02/12/2025, rất đáng tiền")).isEqualTo(OK);
        assertThat(SpamTextFilter.check("Tổng cộng 150.000.000 đồng cho đoàn 20 người, rất hài lòng")).isEqualTo(OK);
        assertThat(SpamTextFilter.check("Great stay, the pool was amazing and staff were friendly")).isEqualTo(OK);
        assertThat(SpamTextFilter.check("海景非常漂亮，服务很好，早餐丰富")).isEqualTo(OK);
    }

    @Test
    void linksAndContactsBlocked() {
        assertThat(SpamTextFilter.check("Đặt phòng giá rẻ hơn tại https://abc.xyz")).isEqualTo(LINK);
        assertThat(SpamTextFilter.check("vào www.giare.vn mà xem")).isEqualTo(LINK);
        assertThat(SpamTextFilter.check("xem thêm ở khachsanre.com nhé")).isEqualTo(LINK);
        assertThat(SpamTextFilter.check("Liên hệ Zalo 0912 345 678 để có giá tốt")).isEqualTo(LINK);
        assertThat(SpamTextFilter.check("Gọi +84912345678")).isEqualTo(LINK);
        assertThat(SpamTextFilter.check("Inbox mình qua ban@gmail.com")).isEqualTo(LINK);
    }

    @Test
    void gibberishBlocked() {
        assertThat(SpamTextFilter.check("aaaaaaaaaaaaaaaaaaaaa")).isEqualTo(GIBBERISH);
        assertThat(SpamTextFilter.check("hahahahahahahahaha")).isEqualTo(GIBBERISH);
        assertThat(SpamTextFilter.check("asdfghjk qwrtpsdf")).isEqualTo(GIBBERISH);
        assertThat(SpamTextFilter.check("123123123123 !!!! ????")).isEqualTo(GIBBERISH);
        assertThat(SpamTextFilter.check("ababab ababab")).isEqualTo(GIBBERISH);
        // Go phim bay co lan vai nguyen am (chu du an bao loi 04/12/2026)
        assertThat(SpamTextFilter.check("nfsdfknsdlknflkddasd")).isEqualTo(GIBBERISH);
        assertThat(SpamTextFilter.check("asdkjaslkdjalksd")).isEqualTo(GIBBERISH);
        assertThat(SpamTextFilter.check("Phòng đẹp nfsdfknsdlknflkddasd")).isEqualTo(GIBBERISH);
        assertThat(SpamTextFilter.check("jkhsdf kjsdhf ksjdhf")).isEqualTo(GIBBERISH);
        // Go bay ngan, nguyen am xen ke (chu du an bao loi lan 2 - 04/12/2026): bat bang mo hinh cap chu
        for (String mash : new String[]{"kjdabsdac", "jkfdsa", "hgfdsa", "lkjhgf", "ksjdhf", "ajsdhka", "fdgdfg",
                "mnbvcx", "zxcvbn", "dsajkd", "kjahsd", "asdasd", "sdfsdf", "fdsfds"}) {
            assertThat(SpamTextFilter.check(mash)).as(mash).isEqualTo(GIBBERISH);
        }
        assertThat(SpamTextFilter.check("Phòng kjdabsdac")).isEqualTo(GIBBERISH);
        // Tu dai that khong bi bat nham
        assertThat(SpamTextFilter.check("Unforgettable experience, wonderful breakfast and strengths of the staff")).isEqualTo(OK);
        assertThat(SpamTextFilter.check("Das Schwimmbad war wunderschön, Frühstück ausgezeichnet")).isEqualTo(OK);
        assertThat(SpamTextFilter.check("Phòng nghiêng nhìn ra biển, khuôn viên thoáng đãng, chuyên nghiệp")).isEqualTo(OK);
        assertThat(SpamTextFilter.check("Jacuzzi, kayak, karaoke, cocktail, sushi, kimchi, seafood barbecue")).isEqualTo(OK);
        assertThat(SpamTextFilter.check("Chambre magnifique, accueil chaleureux, petit déjeuner copieux")).isEqualTo(OK);
        assertThat(SpamTextFilter.check("Zimmer sauber, Personal freundlich, gemütlich und herrlich")).isEqualTo(OK);
        assertThat(SpamTextFilter.check("Anh Nguyễn ở quầy lễ tân rất chu đáo, Halong tuyệt vời")).isEqualTo(OK);
        assertThat(SpamTextFilter.check("phong dep, nhan vien nhiet tinh, se quay lai")).isEqualTo(OK);
        // 1 tu la (ten rieng / tu hiem) trong cau binh thuong khong lam ca cau bi chan
        assertThat(SpamTextFilter.check("The rhythm of the waves was amazing")).isEqualTo(OK);
    }

    @Test
    void repeatedWordBlocked() {
        assertThat(SpamTextFilter.check("tốt tốt tốt tốt tốt tốt tốt")).isEqualTo(REPEATED);
        assertThat(SpamTextFilter.check("đẹp đẹp đẹp đẹp lắm")).isEqualTo(REPEATED);
        assertThat(SpamTextFilter.check("rất rất tốt, phòng đẹp")).isEqualTo(OK);
    }

    @Test
    void meaningfulForRewardPoints() {
        assertThat(SpamTextFilter.meaningful("Phòng sạch sẽ, nhân viên thân thiện")).isTrue();
        assertThat(SpamTextFilter.meaningful("海景非常漂亮，服务很好，早餐丰富")).isTrue();
        assertThat(SpamTextFilter.meaningful("tốt lắm tốt lắm")).isFalse();
        assertThat(SpamTextFilter.meaningful("xem ở abc.com nha mọi người")).isFalse();
        // Diem thuong: du 20 ky tu nhung chi lap 2 tu -> chi duoc diem cham sao
        assertThat(LoyaltyService.reviewPoints("tốt lắm tốt lắm tốt lắm tốt lắm", 0, 0))
                .isEqualTo(LoyaltyService.REVIEW_STARS_POINTS);
        assertThat(LoyaltyService.reviewPoints("Phòng sạch sẽ, nhân viên rất thân thiện", 0, 0))
                .isEqualTo(LoyaltyService.REVIEW_TEXT_POINTS);
    }
}
