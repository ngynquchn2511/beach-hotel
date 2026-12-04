package com.hotel.config.demo;

import com.hotel.service.SpamTextFilter;
import org.junit.jupiter.api.Test;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

// Bo loc spam khong duoc chan nham danh gia that: moi cau danh gia mau (nhieu ngon ngu) deu phai qua
class DemoReviewsNotSpamTest {

    @Test
    void allDemoReviewsPassSpamFilter() {
        Stream.of(DemoTexts.REVIEW_5, DemoTexts.REVIEW_4, DemoTexts.REVIEW_3, DemoTexts.REVIEW_LOW, DemoTexts.REVIEW_EN,
                        DemoTexts.REVIEW_KO, DemoTexts.REVIEW_ZH, DemoTexts.REVIEW_JA, DemoTexts.REVIEW_FR, DemoTexts.REVIEW_DE)
                .flatMap(Stream::of)
                .forEach(text -> assertThat(SpamTextFilter.check(text)).as(text).isEqualTo(SpamTextFilter.Verdict.OK));
    }
}
