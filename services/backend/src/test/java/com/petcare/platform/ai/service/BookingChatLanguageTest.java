package com.petcare.platform.ai.service;

import org.junit.jupiter.api.Test;
import java.time.*;
import static org.assertj.core.api.Assertions.assertThat;
import static com.petcare.platform.ai.service.BookingChatLanguage.*;

class BookingChatLanguageTest {
    private final LocalDate today=LocalDate.of(2026,12,4);
    @Test void slotLookupsKeepTimeAndServiceSeparateAndDoNotDropConstraints() {
        assertThat(slotInquiry("Tìm giờ tắm cho bé Mai vào ngày mai, ưu tiên buổi sáng. Chỉ xem giờ trống, chưa đặt lịch.",
                "Mai", false, today)).isEqualTo(new SlotInquiry("tam", today.plusDays(1), "MORNING"));
        assertThat(slotInquiry("Thế chiều mai thì sao?", "Mimi", true, today))
                .isEqualTo(new SlotInquiry(null, today.plusDays(1), "AFTERNOON"));
        assertThat(slotInquiry("Chiều mai", "Mimi", false, today)).isNull();
        assertThat(slotInquiry("Tìm giờ tắm sáng mai, ưu tiên chị Lan", "Mimi", false, today)).isNull();
        assertThat(slotInquiry("Tìm giờ tắm ngày mai hoặc ngày kia", "Mimi", false, today)).isNull();
    }
    @Test void assistantTextCannotClaimWritesOrOfferMedicationDosages() {
        assertThat(guardAgentReply("Đã đặt lịch thành công.",false)).contains("xác nhận bản nháp");
        assertThat(guardAgentReply("Lịch đã được hủy.",true)).contains("trạng thái");
        assertThat(guardAgentReply("Mình đã thêm pate vào giỏ.",false)).contains("kiểm tra giỏ hàng");
        assertThat(guardAgentReply("Đã cập nhật cân nặng.",false)).contains("cần bạn xác nhận");
        assertThat(guardAgentReply("Liều 2 mg.",false)).contains("bác sĩ thú y").doesNotContain("2 mg", "lịch");
        assertThat(guardAgentReply("Bạn muốn đặt lịch lúc nào?",false)).isEqualTo("Bạn muốn đặt lịch lúc nào?");
    }
    @Test void resolvesVietnameseDatesAndAfternoonAgainstSystemDate() {
        var p=parse("Chiều thứ Bảy đặt tắm cho Milo, khoảng 3 giờ",today);
        assertThat(p.date()).isEqualTo(LocalDate.of(2026,12,5));
        assertThat(p.minute()).isEqualTo(900);
        assertThat(p.period()).isEqualTo("TIME");
        assertThat(p.error()).isNull();
        assertThat(parse("ngày mai",today).date()).isEqualTo(today.plusDays(1));
        assertThat(parse("ngày mốt",today).date()).isEqualTo(today.plusDays(2));
        assertThat(parse("thứ Bảy tuần sau",today).date()).isEqualTo(today.plusDays(8));
    }
    @Test void understandsExplicitDatesTimeRangesAndNoTimePreference() {
        var p=parse("2026-12-05 từ 14h đến 16h",today);
        assertThat(p.date()).isEqualTo(today.plusDays(1));
        assertThat(p.period()).isEqualTo("RANGE");
        assertThat(p.minute()).isEqualTo(840); assertThat(p.untilMinute()).isEqualTo(960);
        assertThat(parse("5/12 lúc 08:30",today).minute()).isEqualTo(510);
        assertThat(parse("giờ nào cũng được",today).period()).isEqualTo("ANY");
        assertThat(parse("3 giờ rưỡi chiều",today).minute()).isEqualTo(930);
    }
    @Test void aTimeRangeCannotOverrideAnInvalidDateOrNormalizeInvalidMinutes() {
        for (String day : new String[]{"31/02/2026", "03/12/2026", "18/12/2026", "cuối tuần"})
            assertThat(parse(day + " từ 14h đến 16h", today).error()).as(day)
                    .isNotNull().isEqualTo(parse(day, today).error());
        assertThat(parse("Ngày mai từ 14:60 đến 16:00", today).error()).isNotNull();
        assertThat(parse("Ngày mai từ 14:30 đến 16:90", today).error()).isNotNull();
        assertThat(parse("17/12/2026 từ 14:30 đến 16:59", today).error()).isNull();
    }

    @Test void asksAgainForAmbiguousInvalidOrOutOfRangeInput() {
        assertThat(parse("cuối tuần",today).date()).isNull();
        assertThat(parse("cuối tuần",today).error()).isNotNull();
        for(String value:new String[]{"31/02/2026","03/12/2026","18/12/2026","99h","3 giờ"}) assertThat(parse(value,today).error()).as(value).isNotNull();
    }
    @Test void ordinaryVietnameseWordsDoNotInventDayOrPeriod() {
        assertThat(parse("đặt một lịch cho bé",today).date()).isNull();
        assertThat(parse("đổi sang bé Milo",today).period()).isNull();
        assertThat(parse("tôi muốn tắm cho bé",today).period()).isNull();
    }
    @Test void confirmationMustBeUnambiguousAndNamesMustMatchWords() {
        for(String yes:new String[]{"đồng ý","Chốt lịch!","Xác nhận đặt lịch"}) assertThat(confirms(yes)).isTrue();
        for(String no:new String[]{"chưa đồng ý","đồng ý nhưng đổi sang ngày mai","đừng xác nhận","ok"}) assertThat(confirms(no)).isFalse();
        assertThat(names("Tắm cho Milo ngày mai","Milo")).isTrue();
        assertThat(names("Tắm cho Milou","Milo")).isFalse();
    }
}
