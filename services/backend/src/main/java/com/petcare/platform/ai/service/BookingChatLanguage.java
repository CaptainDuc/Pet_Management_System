package com.petcare.platform.ai.service;

import java.text.Normalizer;
import java.time.*;
import java.util.Locale;
import java.util.regex.Pattern;

/** Conservative Vietnamese extraction. Ambiguous input is asked again rather than guessed. */
public final class BookingChatLanguage {
    private BookingChatLanguage() {}
    public record Details(LocalDate date, String period, Integer minute, Integer untilMinute,
                          boolean dateMentioned, boolean timeMentioned, String error) {}
    public static String fold(String text) {
        return Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").replace('đ','d').replace('Đ','D').toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ").trim();
    }
    public static boolean names(String text, String name) {
        return Pattern.compile("(?<![a-z0-9])" + Pattern.quote(fold(name)) + "(?![a-z0-9])").matcher(fold(text)).find();
    }
    public static boolean confirms(String text) {
        return fold(text).replaceAll("[.!]+$", "").matches("(dong y|chot lich|xac nhan|xac nhan dat lich|dong y dat lich|chot lich nay|xac nhan lich nay)");
    }
    public static boolean greeting(String text) {
        return fold(text).replaceAll("[.!?,]+$", "").matches("(xin chao|chao|hello|hi|alo)( (shop|ban|petcare|bot|ad|minh|a|nhe|nha|oi))*");
    }
    static final String WELCOME = "Chào bạn! Hôm nay mình có thể giúp gì cho bạn?";
    static final String HELP = "Mình có thể gợi ý dịch vụ và sản phẩm theo ngân sách, báo giá, xem ghi nhận chăm sóc của bé và giúp bạn đặt lịch. Bạn muốn bắt đầu từ đâu?";

    static String socialReply(String text) {
        String q = fold(text).replaceAll("[.!?,]+$", "");
        if (greeting(text)) return q.startsWith("chao") || q.startsWith("xin")
                ? WELCOME : "Chào bạn! Mình là trợ lý của PetCare. Bạn muốn hỏi gì về bé hôm nay?";
        if (q.matches("(cam on|cam on nhieu|thanks|thank you)( (ban|shop|nhe|nha|a|nhieu|lam|petcare))*"))
            return q.contains("nhieu") ? "Mình rất vui vì giúp được bạn. Chúc bạn và bé một ngày thật vui nhé!" : "Rất vui được giúp bạn!";
        if (q.matches("(tam biet|bye|hen gap lai)( (ban|shop|nhe|nha|a|petcare))*")) return "Tạm biệt bạn, hẹn gặp lại ở PetCare!";
        if (q.matches("(ban giup (duoc )?gi|ban (co the )?lam (duoc )?gi|ban la ai|huong dan su dung)( cho (toi|minh))?( vay| a)?")) return HELP;
        return null;
    }

    // Only accept a single day and period. Extra constraints belong to the Agent.
    private static final String DAY = "(?:hom nay|(?:ngay )?mai|ngay kia|\\d{4}-\\d{2}-\\d{2}|\\d{1,2}/\\d{1,2}(?:/\\d{4})?)";
    private static final String PERIOD = "(?:buoi )?(?:sang|trua|chieu|toi)";
    private static final String SLOT_TIME = "(?:vao )?(?:" + DAY + "(?: (?:uu tien )?" + PERIOD + ")?|" + PERIOD + " " + DAY + ")";
    private static final Pattern SLOT_QUERY = Pattern.compile(
            "(?:tim|xem|tra|kiem tra) (?:gio|lich)(?: trong)? (.+?) (" + SLOT_TIME + ")");
    private static final Pattern SLOT_FOLLOW_UP = Pattern.compile(
            "(?:(?:the|con|vay) )?(" + SLOT_TIME + ")(?: thi sao)?");

    record SlotInquiry(String service, LocalDate date, String period) {}

    static SlotInquiry slotInquiry(String text, String petName, boolean hasSelection, LocalDate today) {
        String q = fold(text).replaceAll("[.!?,\\s]+", " ").trim()
                .replaceFirst(" (nhe|a|giup minh)$", "")
                .replaceFirst(" chi xem gio trong( chua dat lich)?$", "");
        var query = SLOT_QUERY.matcher(q);
        var followUp = SLOT_FOLLOW_UP.matcher(q);
        String service = null;
        String time;
        if (query.matches()) {
            service = query.group(1).replaceFirst(" cho (?:be )?" + Pattern.quote(fold(petName)) + "$", "");
            if (service.matches(".*\\b(hoac|neu|thay vi|khong|uu tien)\\b.*")) return null;
            time = query.group(2);
        } else if (hasSelection && followUp.matches()) {
            time = followUp.group(1);
        } else return null;
        var parsed = parse(time, today);
        if (parsed.date() == null || parsed.error() != null) return null;
        String period = parsed.period();
        if (period == null && time.matches(".*\\btoi\\b.*")) period = "EVENING";
        return new SlotInquiry(service, parsed.date(), period == null ? "ANY" : period);
    }
    static String guardAgentReply(String answer, boolean booked) {
        if (CareIntentClassifier.containsDose(answer))
            return "Mình không thể tư vấn liều dùng. Bạn hãy hỏi bác sĩ thú y trực tiếp nhé.";
        String q = fold(answer);
        if (q.matches(".*\\b(da (them|dua|bo) .*vao gio|da (tao don|dat hang|thanh toan|thu tien)|"
                + "(dat hang|thanh toan|tao don) thanh cong)\\b.*"))
            return "Mình chỉ có thể gợi ý sản phẩm. Bạn kiểm tra giỏ hàng và xác nhận đơn trong Cửa hàng nhé.";
        if (q.matches(".*\\b(da (luu|cap nhat|sua|tao|xoa) (thong tin |lai )?(ho so|can nang|di ung)|"
                + "cap nhat ho so thanh cong)\\b.*"))
            return "Bạn có thể kiểm tra hồ sơ hiện tại của bé. Mọi thay đổi đều cần bạn xác nhận trong ứng dụng.";
        if (q.matches(".*\\b(da (dat|tao|huy|doi|xac nhan) lich|da giu cho|lich (hen )?da duoc (dat|tao|xac nhan|huy)|"
                + "(dat|tao|huy|doi) lich (hen )?thanh cong)\\b.*"))
            return booked ? "Bạn có thể xem trạng thái mới nhất của lịch hẹn trong mục Lịch hẹn."
                    : "Mình chưa thay đổi lịch hẹn. Khi đặt lịch mới, bạn cần xem và xác nhận bản nháp trong ứng dụng.";
        return answer;
    }

    static Details alternative(String text, LocalDate today) {
        var fallback = Pattern.compile("\\bneu (?:khong (?:co|con)(?: gio| cho| lich)?|het (?:gio|cho|lich)|kin lich)(?: thi)? (?:tim|xem|thu|kiem tra) (.+)")
                .matcher(fold(text));
        if (!fallback.find()) return null;
        var option = parse(fallback.group(1).split("[.!?]",2)[0],today);
        return option.error() == null && option.date() != null ? option : null;
    }

    public static Details parse(String message, LocalDate today) {
        String t = fold(message.toLowerCase(Locale.ROOT).replace("mài", "dũa")).replaceAll("\\bmai (?=dua\\b|mong\\b)", "");
        LocalDate date = null;
        String period = null, error = null;
        Integer minute = null, until = null;
        boolean dateMentioned = false, timeMentioned = false;
        var iso = Pattern.compile("(?<!\\d)(\\d{4})-(\\d{2})-(\\d{2})(?!\\d)").matcher(t);
        var slash = Pattern.compile("(?<!\\d)(\\d{1,2})/(\\d{1,2})(?:/(\\d{4}))?(?!\\d)").matcher(t);
        var weekday = Pattern.compile("\\b(?:thu\\s*([2-7]|hai|ba|tu|nam|sau|bay)|chu nhat)\\b").matcher(t);
        try {
            if (iso.find()) {
                dateMentioned = true; date = LocalDate.of(Integer.parseInt(iso.group(1)), Integer.parseInt(iso.group(2)), Integer.parseInt(iso.group(3)));
            } else if (slash.find()) {
                dateMentioned = true; date = LocalDate.of(slash.group(3) == null ? today.getYear() : Integer.parseInt(slash.group(3)), Integer.parseInt(slash.group(2)), Integer.parseInt(slash.group(1)));
            } else if (t.contains("ngay kia") || t.contains("ngay mot") || t.equals("mot") || message.toLowerCase(Locale.ROOT).contains("mốt")) { dateMentioned = true; date = today.plusDays(2); }
            else if (t.matches(".*\\bmai\\b.*")) { dateMentioned = true; date = today.plusDays(1); }
            else if (t.contains("hom nay")) { dateMentioned = true; date = today; }
            else if (weekday.find()) {
                dateMentioned = true;
                String w = weekday.group(1);
                int day = w == null ? 7 : switch (w) {
                    case "2", "hai" -> 1; case "3", "ba" -> 2; case "4", "tu" -> 3;
                    case "5", "nam" -> 4; case "6", "sau" -> 5; default -> 6;
                };
                if (t.contains("tuan sau")) date = today.minusDays(today.getDayOfWeek().getValue()-1).plusWeeks(1).plusDays(day-1);
                else date = today.plusDays(Math.floorMod(day-today.getDayOfWeek().getValue(),7));
            } else if (t.contains("cuoi tuan") || t.contains("tuan sau")) { dateMentioned = true; error = "Bạn muốn đặt ngày nào cụ thể? Bạn có thể nhắn ngày dạng DD/MM."; }
        } catch (DateTimeException ex) { error = "Ngày này chưa hợp lệ. Bạn kiểm tra lại ngày/tháng giúp mình nhé."; }
        if (date != null && (date.isBefore(today) || date.isAfter(today.plusDays(13)))) error = "Mình nhận lịch từ hôm nay đến " + today.plusDays(13) + ". Bạn chọn một ngày trong khoảng này nhé.";
        if (error != null) return new Details(date, null, null, null, dateMentioned, false, error);
        if (Pattern.compile("(?<!doi )(?<!chuyen )\\bsang\\b").matcher(t).find()) period="MORNING";
        if (t.matches(".*\\btrua\\b.*")) period="NOON";
        if (t.matches(".*\\bchieu\\b.*")) period="AFTERNOON";
        if (t.contains("buoi toi") || t.contains("toi mai") || t.contains("toi nay") || t.equals("toi") || t.endsWith(" toi")) period="EVENING";
        if (t.contains("gio nao cung duoc") || t.contains("buoi nao cung duoc") || t.contains("ca ngay") || t.contains("bat ky")) period="ANY";
        var time = Pattern.compile("(?<![\\d/:-])(\\d{1,2})\\s*(?::\\s*(\\d{2})|h\\s*(\\d{1,2})?|gio\\s*(ruoi|\\d{1,2})?)(?!\\d)").matcher(t);
        if (time.find()) {
            timeMentioned = true;
            int h = Integer.parseInt(time.group(1));
            String m = time.group(2) != null ? time.group(2) : time.group(3) != null ? time.group(3) : time.group(4);
            int mins = m == null ? 0 : m.equals("ruoi") ? 30 : Integer.parseInt(m);
            if (("AFTERNOON".equals(period) || "EVENING".equals(period) || "NOON".equals(period)) && h < 12) h+=12;
            if (h>23 || mins>59 || (h<8 && period==null)) error="Bạn ghi giờ theo dạng 24 giờ giúp mình nhé, ví dụ 15:00 hoặc 3 giờ chiều.";
            else { minute=h*60+mins; period="TIME"; }
        }
        String timeText=t.replaceAll("\\d{4}-\\d{2}-\\d{2}", "");
        var range = Pattern.compile("(?:tu\\s*)?(\\d{1,2})(?::(\\d{2})|h)?\\s*(?:den|-|toi)\\s*(\\d{1,2})(?::(\\d{2})|h)?(?:\\s*gio)?").matcher(timeText);
        // Hyphens in ISO dates are not time ranges; only accept explicit time context.
        if (range.find() && (timeText.contains("gio") || timeText.contains("h") || timeText.contains(":"))) {
            timeMentioned = true;
            int from=Integer.parseInt(range.group(1)), to=Integer.parseInt(range.group(3));
            boolean pm=t.contains("chieu") || t.contains("buoi toi");
            if (pm && from<12) from+=12;
            if (pm && to<12) to+=12;
            int startMinutes = range.group(2) == null ? 0 : Integer.parseInt(range.group(2));
            int endMinutes = range.group(4) == null ? 0 : Integer.parseInt(range.group(4));
            int a=from*60+startMinutes;
            int b=to*60+endMinutes;
            if (from>23 || to>23 || startMinutes>59 || endMinutes>59 || a>=b) error="Khung giờ chưa rõ. Bạn nhắn ví dụ ‘từ 14h đến 16h’ nhé.";
            else { minute=a; until=b; period="RANGE"; error=null; }
        }
        timeMentioned |= period!=null;
        return new Details(date,period,minute,until,dateMentioned,timeMentioned,error);
    }
    public static boolean inPeriod(String period, Integer minute, Integer until, LocalTime time) {
        int m=time.getHour()*60+time.getMinute();
        if (period==null) return false;
        return switch(period) {
            case "TIME" -> minute!=null && m==minute;
            case "RANGE" -> minute!=null && until!=null && m>=minute && m<=until;
            case "MORNING" -> m>=6*60 && m<12*60;
            case "NOON" -> m>=12*60 && m<14*60;
            case "AFTERNOON" -> m>=13*60 && m<18*60;
            case "EVENING" -> m>=18*60 && m<22*60;
            default -> true;
        };
    }
}
