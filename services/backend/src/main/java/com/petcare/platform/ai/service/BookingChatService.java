package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.platform.ai.dto.BookingChat.*;
import com.petcare.platform.booking.dto.*;
import com.petcare.platform.booking.service.BookingService;
import com.petcare.platform.common.exception.*;
import com.petcare.platform.loyalty.service.LoyaltyService;
import com.petcare.platform.pet.domain.Pet;
import com.petcare.platform.pet.repository.PetRepository;
import com.petcare.platform.schedule.service.ScheduleService;
import com.petcare.platform.servicecatalog.domain.CareService;
import com.petcare.platform.servicecatalog.repository.CareServiceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import static com.petcare.platform.ai.service.BookingChatLanguage.*;

@Service
@RequiredArgsConstructor
public class BookingChatService {
    private static final ZoneId ZONE=ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final PetRepository pets;
    private final CareServiceRepository services;
    private final ScheduleService schedules;
    private final BookingService bookings;
    private final LoyaltyService loyalty;

    public static class DraftUnavailable extends RuntimeException {
        public DraftUnavailable(Throwable cause) { super(cause); }
    }
    private record Session(UUID id, long revision, State state, String lastRequest, String lastResponse, Instant expiresAt) {}

    private Session lock(UUID user, UUID id) {
        return jdbc.query("SELECT * FROM booking_chat_sessions WHERE id=? AND customer_id=? FOR UPDATE",
                (rs,i)->new Session(rs.getObject("id",UUID.class),rs.getLong("revision"),decode(rs.getString("state"),State.class),
                        rs.getString("last_request_id"),rs.getString("last_response"),rs.getTimestamp("expires_at").toInstant()),id,user)
                .stream().findFirst().orElseThrow(()->new ResourceNotFoundException("Conversation",id));
    }
    private <T> T decode(String value, Class<T> type) {
        try { return json.readValue(value,type); } catch (Exception ex) { throw new IllegalStateException("Invalid chat data",ex); }
    }
    private String encode(Object value) {
        try { return json.writeValueAsString(value); } catch (Exception ex) { throw new IllegalStateException("Cannot save chat",ex); }
    }
    private List<Pet> getUserPets(UUID user, List<String> tools) {
        tools.add("get_user_pets");
        return pets.findByOwnerIdAndActiveTrue(user).stream().sorted(Comparator.comparing(Pet::getName)).toList();
    }
    private List<CareService> getServices(List<String> tools) {
        tools.add("get_services");
        return services.findAll().stream().filter(CareService::isActive).sorted(Comparator.comparing(CareService::getName)).toList();
    }
    private List<Slot> findSlots(State s, List<String> tools) {
        if(s.petId==null || s.serviceId==null || s.date==null || s.period==null) return List.of();
        tools.add("find_available_slots");
        return schedules.availableSlots(s.date,null,List.of(s.serviceId),false,s.petId).staff().stream()
                .flatMap(staff->staff.slots().stream().filter(slot->slot.available() && slot.startTime().toInstant().isAfter(Instant.now()))
                        .map(slot->new Slot(slot.slotId(),staff.staffId(),staff.staffName(),slot.startTime(),slot.endTime())))
                .sorted(Comparator.comparing(Slot::startTime).thenComparing(Slot::staffName,Comparator.nullsLast(String::compareTo)))
                .toList();
    }
    private Draft prepare(State s, Pet pet, CareService service, Slot slot, UUID user, List<String> tools) {
        tools.add("prepare_booking_draft");
        int percent=loyalty.getDiscountPercent(loyalty.getOrCreateAccount(user).getTier());
        BigDecimal discount=service.getBasePrice().multiply(BigDecimal.valueOf(percent)).divide(BigDecimal.valueOf(100),0,RoundingMode.HALF_UP);
        return new Draft(UUID.randomUUID(),pet.getId(),pet.getName(),service.getId(),service.getName(),slot,
                service.getBasePrice(),discount,service.getBasePrice().subtract(discount),service.getDurationMinutes(),
                pet.getNotes(),Instant.now().plusSeconds(600));
    }

    @Transactional
    public Response turn(UUID user, Request request) {
        Session session;
        if(request.conversationId()==null) {
            if(!Set.of("START","MESSAGE").contains(request.action())) throw new BusinessException("Vui lòng mở cuộc trò chuyện trước.");
            UUID id=UUID.randomUUID();
            jdbc.update("INSERT INTO booking_chat_sessions(id,customer_id,expires_at) VALUES (?,?,now()+interval '24 hours')",id,user);
            session=lock(user,id);
        } else session=lock(user,request.conversationId());
        if(request.requestId().equals(session.lastRequest()) && session.lastResponse()!=null) return decode(session.lastResponse(),Response.class);
        State s=session.state();
        if(s.bookingId!=null) return finish(session,request,"Lịch đã được tạo. Bạn có thể xem chi tiết hoặc mở cuộc trò chuyện mới để đặt lịch khác.",List.of(),List.of(),bookings.get(user,s.bookingId),List.of());
        if(session.expiresAt().isBefore(Instant.now())) throw new ConflictException("CHAT_EXPIRED: Vui lòng mở cuộc trò chuyện mới.");
        if(request.conversationId()!=null && (request.revision()==null || request.revision()!=session.revision()))
            throw new ConflictException("CHAT_CHANGED: Cuộc trò chuyện đã thay đổi. Vui lòng cập nhật trước khi tiếp tục.");
        List<String> tools=new ArrayList<>();
        List<Pet> owned=getUserPets(user,tools);
        List<CareService> catalog=getServices(tools);
        if("MESSAGE".equals(request.action()) && (request.message()==null || request.message().isBlank())) throw new BusinessException("Bạn nhập nội dung tin nhắn nhé.");
        if(request.message()!=null && !request.message().isBlank()) s.messages.add(new Message("user",request.message().trim()));
        if(owned.isEmpty()) { s.petId=null; s.draft=null; return finish(session,request,"Bạn thêm hồ sơ chó hoặc mèo trong mục Thú cưng trước, rồi quay lại đặt lịch nhé.",List.of(),List.of(),null,tools); }
        if(catalog.isEmpty()) return finish(session,request,"Cơ sở chưa có dịch vụ khả dụng. Bạn liên hệ cơ sở để được hỗ trợ nhé.",List.of(),List.of(),null,tools);
        if(owned.stream().noneMatch(p->p.getId().equals(s.petId))) { s.petId=null; s.draft=null; }
        if(catalog.stream().noneMatch(v->v.getId().equals(s.serviceId))) { s.serviceId=null; s.draft=null; }
        String autoPet="";
        if(s.petId==null && owned.size()==1 && session.revision()==0) { s.petId=owned.getFirst().getId(); autoPet="Mình chọn bé "+owned.getFirst().getName()+" trong hồ sơ của bạn. "; }
        boolean confirm="CONFIRM".equals(request.action()) || ("MESSAGE".equals(request.action()) && confirms(request.message()));
        if(confirm) return confirm(session,request,user,owned,catalog,tools);
        if("MESSAGE".equals(request.action()) && fold(request.message()).matches("(huy|huy ban nhap|khong dat nua|thoi|dung dat lich)")) {
            invalidate(s); s.serviceId=null; s.date=null; s.period=null; s.minute=null; s.untilMinute=null; s.awaiting="SERVICE";
            return finish(session,request,"Mình đã bỏ bản nháp, chưa tạo lịch nào. Khi cần đặt lại, bạn chọn dịch vụ bên dưới nhé.",
                    catalog.stream().map(v->new Choice(v.getId(),v.getName(),v.getBasePrice().toPlainString()+" đ · "+v.getDurationMinutes()+" phút","SERVICE")).toList(),List.of(),null,tools);
        }
        if("PET".equals(request.action())) {
            if(owned.stream().noneMatch(p->p.getId().equals(request.choiceId()))) throw new ResourceNotFoundException("Pet",request.choiceId());
            s.petId=request.choiceId(); invalidate(s);
        } else if("SERVICE".equals(request.action())) {
            if(catalog.stream().noneMatch(p->p.getId().equals(request.choiceId()))) throw new ResourceNotFoundException("Service",request.choiceId());
            s.serviceId=request.choiceId(); invalidate(s);
        } else if("SLOT".equals(request.action())) {
            if(s.offers.stream().noneMatch(o->o.id().equals(request.choiceId()))) throw new ConflictException("Khung giờ chưa được đề xuất. Bạn chọn lại nhé.");
            Slot selected=findSlots(s,tools).stream().filter(o->o.id().equals(request.choiceId())).findFirst().orElse(null);
            if(selected==null) { invalidate(s); return suggest(session,request,user,owned,catalog,tools,"Khung giờ vừa hết chỗ. "); }
            s.draft=prepare(s,pet(s,owned),service(s,catalog),selected,user,tools); s.awaiting="CONFIRM";
            return draftResponse(session,request,tools);
        } else if("MESSAGE".equals(request.action())) {
            String text=request.message();
            if(fold(text).startsWith("khong ") || fold(text).matches(".*\\bkhong (chon|phai|muon)\\b.*")) {
                invalidate(s);
                if(owned.stream().anyMatch(p->names(text,p.getName()))) s.petId=null;
                if(catalog.stream().anyMatch(v->names(text,v.getName()))) s.serviceId=null;
                var rejected=parse(text,LocalDate.now(ZONE));
                if(rejected.dateMentioned()) s.date=null;
                s.period=null; s.minute=null; s.untilMinute=null;
                return suggest(session,request,user,owned,catalog,tools,"Mình bỏ lựa chọn vừa từ chối để tránh đặt nhầm. ");
            }
            // A number refers only to the choices most recently presented by this conversation.
            var number=java.util.regex.Pattern.compile("^(?:chon |lay |khung |gio )?([1-9][0-9]?)$").matcher(fold(text));
            if(number.matches() && s.awaiting!=null) {
                int index=Integer.parseInt(number.group(1))-1;
                if("PET".equals(s.awaiting) && index<owned.size()) { s.petId=owned.get(index).getId(); invalidate(s); }
                else if("SERVICE".equals(s.awaiting) && index<catalog.size()) { s.serviceId=catalog.get(index).getId(); invalidate(s); }
                else if("SLOT".equals(s.awaiting) && index<s.offers.size()) {
                    UUID choice=s.offers.get(index).id();
                    Slot selected=findSlots(s,tools).stream().filter(o->o.id().equals(choice)).findFirst().orElse(null);
                    if(selected!=null) { s.draft=prepare(s,pet(s,owned),service(s,catalog),selected,user,tools); s.awaiting="CONFIRM"; return draftResponse(session,request,tools); }
                    invalidate(s);
                }
            } else {
                invalidate(s);
                var petMatches=owned.stream().filter(p->names(text,p.getName())).toList();
                if(petMatches.size()==1) s.petId=petMatches.getFirst().getId();
                else if(petMatches.size()>1) s.petId=null;
                else {
                    var named=java.util.regex.Pattern.compile("(?:doi (?:sang )?be|be ten|cho be|cho)\\s+([a-z0-9]+)").matcher(fold(text));
                    if(named.find() && !Set.of("be","cho","meo","toi","minh","di","vao","ngay","buoi").contains(named.group(1))) s.petId=null;
                }
                var exact=catalog.stream().filter(v->names(text,v.getName())).toList();
                boolean serviceMentioned=!exact.isEmpty();
                if(exact.size()==1) s.serviceId=exact.getFirst().getId();
                else {
                    String q=fold(text);
                    String keyword=q.contains("cat tia")?"cat tia":q.contains("tam")?"tam":q.contains("cao long")?"cao long":null;
                    if(keyword!=null) {
                        serviceMentioned=true;
                        var matches=catalog.stream().filter(v->fold(v.getName()).contains(keyword)).toList();
                        s.serviceId=matches.size()==1?matches.getFirst().getId():null;
                    } else if(exact.size()>1 || q.contains("dich vu khac") || q.contains("doi dich vu") || q.contains("nhuom")) s.serviceId=null;
                }
                var details=parse(text,LocalDate.now(ZONE));
                if(details.error()!=null && Set.of("AFTERNOON","NOON","EVENING").contains(s.period==null?"":s.period)) {
                    details=parse(text+" buổi "+("AFTERNOON".equals(s.period)?"chiều":"NOON".equals(s.period)?"trưa":"tối"),LocalDate.now(ZONE));
                }
                if(details.dateMentioned()) s.date=details.date();
                if(details.timeMentioned()) { s.period=details.period(); s.minute=details.minute(); s.untilMinute=details.untilMinute(); }
                if(details.error()!=null) {
                    if(details.timeMentioned()) { s.period=null; s.minute=null; s.untilMinute=null; }
                    return finish(session,request,details.error(),List.of(),List.of(),null,tools);
                }
                if(petMatches.isEmpty() && !serviceMentioned && !details.dateMentioned() && !details.timeMentioned()
                        && s.petId!=null && s.serviceId!=null && s.date!=null && s.period!=null) {
                    s.awaiting="CLARIFY";
                    return finish(session,request,"Mình chưa rõ thông tin bạn muốn đổi. Bạn nhắn tên bé, tên dịch vụ, ngày hoặc buổi/giờ cụ thể giúp mình nhé; bản nháp cũ đã được bỏ để tránh đặt nhầm.",List.of(),List.of(),null,tools);
                }
            }
        }
        return suggest(session,request,user,owned,catalog,tools,autoPet);
    }
    private void invalidate(State s) { s.draft=null; s.offers=new ArrayList<>(); }
    private Pet pet(State s,List<Pet> owned) { return owned.stream().filter(p->p.getId().equals(s.petId)).findFirst().orElseThrow(); }
    private CareService service(State s,List<CareService> catalog) { return catalog.stream().filter(p->p.getId().equals(s.serviceId)).findFirst().orElseThrow(); }
    private Response suggest(Session session,Request request,UUID user,List<Pet> owned,List<CareService> catalog,List<String> tools,String prefix) {
        State s=session.state();
        if(s.petId==null) { s.awaiting="PET"; return finish(session,request,prefix+"Bạn muốn đặt lịch cho bé nào?",owned.stream().map(p->new Choice(p.getId(),p.getName(),p.getSpecies(),"PET")).toList(),List.of(),null,tools); }
        if(s.serviceId==null) { s.awaiting="SERVICE"; return finish(session,request,prefix+"Bạn muốn chọn dịch vụ nào cho "+pet(s,owned).getName()+"?",catalog.stream().map(v->new Choice(v.getId(),v.getName(),v.getBasePrice().toPlainString()+" đ · "+v.getDurationMinutes()+" phút","SERVICE")).toList(),List.of(),null,tools); }
        if(s.date==null) { s.awaiting="DATE"; return finish(session,request,prefix+"Bạn muốn đặt ngày nào"+(s.period==null?" và vào buổi sáng, chiều hay một giờ cụ thể":"")+"?",List.of(),List.of(),null,tools); }
        if(s.date.isBefore(LocalDate.now(ZONE)) || s.date.isAfter(LocalDate.now(ZONE).plusDays(13))) { s.date=null; invalidate(s); return finish(session,request,"Ngày đã nằm ngoài khoảng đặt lịch 14 ngày. Bạn chọn lại ngày giúp mình nhé.",List.of(),List.of(),null,tools); }
        if(s.period==null) { s.awaiting="TIME"; return finish(session,request,prefix+"Ngày "+s.date.format(DATE)+", bạn muốn buổi sáng, chiều hay giờ nào cụ thể? Bạn cũng có thể chọn ‘giờ nào cũng được’.",List.of(),List.of(),null,tools); }
        List<Slot> all=findSlots(s,tools);
        List<Slot> matches=all.stream().filter(o->inPeriod(s.period,s.minute,s.untilMinute,o.startTime().toLocalTime())).toList();
        if("TIME".equals(s.period) && matches.size()==1) { s.draft=prepare(s,pet(s,owned),service(s,catalog),matches.getFirst(),user,tools); s.awaiting="CONFIRM"; return draftResponse(session,request,tools); }
        List<Slot> options=matches.isEmpty()?all:matches;
        if(matches.isEmpty() && s.minute!=null) options=options.stream().sorted(Comparator.comparingInt(o->Math.abs(o.startTime().getHour()*60+o.startTime().getMinute()-s.minute))).toList();
        if(!"TIME".equals(s.period) || matches.isEmpty()) {
            Map<OffsetDateTime,Slot> hours=new LinkedHashMap<>();
            options.forEach(o->hours.putIfAbsent(o.startTime(),o));
            options=new ArrayList<>(hours.values());
        }
        s.offers=options.stream().limit(3).toList(); s.awaiting="SLOT";
        String answer=s.offers.isEmpty()?"Ngày "+s.date.format(DATE)+" chưa có giờ phù hợp còn trống. Bạn muốn đổi sang ngày nào?"
                :matches.isEmpty()?"Khung giờ bạn muốn hiện không còn chỗ phù hợp. Đây là các lựa chọn còn trống gần nhất trong ngày "+s.date.format(DATE)+"; bạn chọn một giờ nhé."
                :"Ngày "+s.date.format(DATE)+" có các khung giờ phù hợp sau. Bạn chọn một giờ và người phụ trách nhé.";
        return finish(session,request,prefix+answer,List.of(),s.offers,null,tools);
    }
    private Response draftResponse(Session session,Request request,List<String> tools) {
        Draft d=session.state().draft;
        String warning=d.careNotes()!=null && !d.careNotes().isBlank()?" Mình sẽ chuyển lưu ý trong hồ sơ của bé cho nhân viên.":"";
        return finish(session,request,"Mình đã chuẩn bị bản nháp cho "+d.petName()+". Bạn kiểm tra thẻ bên dưới rồi bấm Xác nhận đặt lịch hoặc nhắn ‘chốt lịch’. Bản nháp chưa giữ chỗ."+warning,List.of(),List.of(),null,tools);
    }
    private Response confirm(Session session,Request request,UUID user,List<Pet> owned,List<CareService> catalog,List<String> tools) {
        State s=session.state(); Draft draft=s.draft;
        if(draft==null || !"CONFIRM".equals(s.awaiting)) return suggest(session,request,user,owned,catalog,tools,"Mình cần hoàn tất thông tin và hiển thị bản nháp trước khi xác nhận. ");
        if("CONFIRM".equals(request.action()) && !draft.id().equals(request.draftId())) throw new ConflictException("DRAFT_CHANGED: Vui lòng kiểm tra bản nháp mới nhất.");
        if(draft.expiresAt().isBefore(Instant.now())) { invalidate(s); return suggest(session,request,user,owned,catalog,tools,"Bản nháp đã hết hạn. Mình kiểm tra lại giờ giúp bạn. "); }
        Slot current=findSlots(s,tools).stream().filter(o->o.id().equals(draft.slot().id())).findFirst().orElse(null);
        if(current==null) { invalidate(s); return suggest(session,request,user,owned,catalog,tools,"Giờ vừa được người khác đặt. "); }
        Draft fresh=prepare(s,pet(s,owned),service(s,catalog),current,user,tools);
        if(fresh.total().compareTo(draft.total())!=0 || fresh.subtotal().compareTo(draft.subtotal())!=0 || fresh.durationMinutes()!=draft.durationMinutes()
                || !Objects.equals(fresh.careNotes(),draft.careNotes()) || !sameSlot(current,draft.slot())) {
            s.draft=fresh; return finish(session,request,"Thông tin hoặc giá đã thay đổi. Bạn kiểm tra lại bản nháp mới rồi xác nhận nhé.",List.of(),List.of(),null,tools);
        }
        tools.add("confirm_booking");
        try {
            BookingResponse result=bookings.create(user,new CreateBookingRequest(draft.petId(),draft.careNotes(),null,
                    List.of(new BookingItemRequest(draft.serviceId(),draft.slot().id(),null,draft.slot().staffId(),draft.careNotes()))));
            if(result.totalAmount().compareTo(draft.total())!=0) throw new DraftUnavailable(new IllegalStateException("Price changed"));
            s.bookingId=result.id(); s.draft=null; s.offers=List.of(); s.awaiting="COMPLETED";
            return finish(session,request,"Đặt lịch thành công. Mã lịch BK-"+result.id().toString().substring(0,8).toUpperCase(Locale.ROOT)+". Bạn có thể xem lịch hoặc thanh toán bên dưới.",List.of(),List.of(),result,tools);
        } catch(ConflictException | BusinessException ex) { throw new DraftUnavailable(ex); }
    }
    private boolean sameSlot(Slot a,Slot b) {
        return a.id().equals(b.id()) && a.staffId().equals(b.staffId())
                && Objects.equals(a.staffName(),b.staffName())
                && a.startTime().toInstant().equals(b.startTime().toInstant()) && a.endTime().toInstant().equals(b.endTime().toInstant());
    }
    @Transactional
    public Response recover(UUID user,Request request) {
        Session session=lock(user,request.conversationId());
        if(session.state().bookingId!=null) return finish(session,request,"Lịch đã được tạo.",List.of(),List.of(),bookings.get(user,session.state().bookingId),List.of());
        if(request.revision()==null || request.revision()!=session.revision()) return decode(session.lastResponse(),Response.class);
        invalidate(session.state());
        List<String> tools=new ArrayList<>();
        return suggest(session,request,user,getUserPets(user,tools),getServices(tools),tools,"Lịch hoặc giá vừa thay đổi nên chưa tạo lịch. Mình kiểm tra lại các lựa chọn cho bạn. ");
    }
    @Transactional(readOnly=true)
    public Response get(UUID user,UUID id) {
        var values=jdbc.query("SELECT last_response FROM booking_chat_sessions WHERE id=? AND customer_id=? AND expires_at>now()",(rs,i)->rs.getString(1),id,user);
        if(values.isEmpty() || values.getFirst()==null) throw new ResourceNotFoundException("Conversation",id);
        Response response=decode(values.getFirst(),Response.class);
        if(response.booking()==null) return response;
        return new Response(response.conversationId(),response.revision(),OffsetDateTime.now(ZONE),response.stage(),response.answer(),
                response.choices(),response.slots(),response.draft(),bookings.get(user,response.booking().id()),response.messages(),response.tools());
    }
    private Response finish(Session session,Request request,String answer,List<Choice> choices,List<Slot> slots,BookingResponse booking,List<String> tools) {
        State s=session.state(); s.messages.add(new Message("assistant",answer));
        if(s.messages.size()>40) s.messages=new ArrayList<>(s.messages.subList(s.messages.size()-40,s.messages.size()));
        Response response=new Response(session.id(),session.revision()+1,OffsetDateTime.now(ZONE),s.awaiting==null?"COLLECTING":s.awaiting,answer,choices,slots,s.draft,booking,List.copyOf(s.messages),List.copyOf(tools));
        jdbc.update("UPDATE booking_chat_sessions SET revision=?,state=?,last_request_id=?,last_response=?,confirmed_booking_id=?,updated_at=now() WHERE id=?",
                response.revision(),encode(s),request.requestId(),encode(response),s.bookingId,session.id());
        return response;
    }
}
