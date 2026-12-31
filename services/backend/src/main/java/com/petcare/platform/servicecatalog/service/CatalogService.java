package com.petcare.platform.servicecatalog.service;

import com.petcare.platform.audit.service.AuditLogService;
import com.petcare.platform.common.security.SecurityUtils;
import com.petcare.platform.common.exception.ResourceNotFoundException;
import com.petcare.platform.common.exception.BusinessException;
import com.petcare.platform.servicecatalog.domain.CareService;
import com.petcare.platform.servicecatalog.domain.ServiceCategory;
import com.petcare.platform.servicecatalog.dto.CategoryResponse;
import com.petcare.platform.servicecatalog.dto.CreateCategoryRequest;
import com.petcare.platform.servicecatalog.dto.CreateServiceRequest;
import com.petcare.platform.servicecatalog.dto.ServiceResponse;
import com.petcare.platform.servicecatalog.repository.CareServiceRepository;
import com.petcare.platform.servicecatalog.repository.ServiceCategoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CatalogService {

    private final CareServiceRepository serviceRepository;
    private final ServiceCategoryRepository categoryRepository;
    private final AuditLogService auditLogService;
    private final com.petcare.platform.common.outbox.OutboxService outbox;

    private void notifyIndex(UUID id, String action) {
        outbox.append("Service", id, "petcare.catalog", "service." + action, java.util.Map.of("id", id));
    }

    @Transactional(readOnly = true)
    public List<CareService> selection(List<UUID> ids) {
        if (ids == null || ids.isEmpty()) throw new BusinessException("Vui lòng chọn ít nhất một dịch vụ.");
        var selected = ids.stream().map(this::findActive).toList();
        validateSelection(selected);
        return selected;
    }

    /** Load alternative plans together, validating each independently and retaining step order. */
    @Transactional(readOnly = true)
    public List<List<Integer>> planDurations(List<List<UUID>> plans) {
        var ids = plans.stream().flatMap(List::stream).collect(Collectors.toSet());
        var active = serviceRepository.activeWithComponents(ids).stream()
                .collect(Collectors.toMap(CareService::getId, item -> item));
        return plans.stream().map(plan -> {
            if (plan.isEmpty()) throw new BusinessException("Vui lòng chọn ít nhất một dịch vụ.");
            var selected = plan.stream().map(id -> {
                var item = active.get(id);
                if (item == null) throw new ResourceNotFoundException("Service", id);
                return item;
            }).toList();
            validateSelection(selected);
            return selected.stream().map(CareService::getDurationMinutes).toList();
        }).toList();
    }

    public static void validateSelection(List<CareService> selected) {
        for (int i = 0; i < selected.size(); i++) {
            var service = selected.get(i);
            if (CareService.repeatedWork(service.performedComponents()))
                throw new BusinessException("Combo có công việc trùng nhau. Vui lòng chọn dịch vụ khác.");
            for (var prior : selected.subList(0, i)) {
                if (service.getId().equals(prior.getId()))
                    throw new BusinessException("Booking services overlap: dịch vụ “" + service.getName()
                            + "” được chọn hai lần, trùng công việc. Vui lòng chỉ chọn một lần.");
                if (service.overlaps(prior))
                    throw new BusinessException("“" + prior.getName() + "” và “" + service.getName()
                            + "” trùng công việc. Vui lòng chỉ chọn một dịch vụ.");
            }
        }
    }

    // ─── Dịch vụ ───────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public Page<ServiceResponse> listServices(UUID categoryId, String search, Pageable pageable) {
        Specification<CareService> spec =
                (root, query, cb) -> cb.isTrue(root.<Boolean>get("active"));

        if (categoryId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("categoryId"), categoryId));
        }
        if (search != null && !search.isBlank()) {
            String like = "%" + search.trim().toLowerCase() + "%";
            spec = spec.and((root, query, cb) -> cb.like(cb.lower(root.<String>get("name")), like));
        }
        return serviceRepository.findAll(spec, pageable).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public List<ServiceResponse> managementList() {
        return serviceRepository.findAll(Sort.by("name")).stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public ServiceResponse getService(UUID id) {
        return toResponse(findActive(id));
    }

    @Transactional
    public ServiceResponse createService(CreateServiceRequest request) {
        CareService service = new CareService();
        apply(service, request, lockSelection(null, request.includedServiceIds()));
        ServiceResponse created = toResponse(serviceRepository.save(service));
        auditLogService.logChange("SERVICE_CREATED", "Service", created.id(), SecurityUtils.getCurrentUserId().orElse(null), null, created);
        notifyIndex(created.id(), "created");
        return created;
    }

    @Transactional
    public ServiceResponse updateService(UUID id, CreateServiceRequest request) {
        var locked = lockSelection(id, request.includedServiceIds());
        CareService service = activeService(id, locked);
        ServiceResponse before = toResponse(service);
        apply(service, request, locked);
        ServiceResponse updated = toResponse(serviceRepository.save(service));
        auditLogService.logChange("SERVICE_UPDATED", "Service", id, SecurityUtils.getCurrentUserId().orElse(null), before, updated);
        notifyIndex(updated.id(), "updated");
        return updated;
    }

    @Transactional
    public void deactivateService(UUID id) {
        CareService service = activeService(id, serviceRepository.lockServices(List.of(id)));
        if (serviceRepository.existsByActiveTrueAndIncludedServiceIdsContaining(id))
            throw new BusinessException("Hãy gỡ dịch vụ khỏi các combo đang mở bán trước khi ngừng cung cấp.");
        ServiceResponse before = toResponse(service);
        service.setActive(false);
        notifyIndex(id, "deactivated");
        serviceRepository.save(service);
        auditLogService.logChange("SERVICE_DEACTIVATED", "Service", id, SecurityUtils.getCurrentUserId().orElse(null), before, toResponse(service));
    }

    // ─── Danh mục ──────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<CategoryResponse> listCategories() {
        return categoryRepository.findAll(Sort.by("name")).stream()
                .map(this::toResponse).toList();
    }

    @Transactional
    public CategoryResponse createCategory(CreateCategoryRequest request) {
        ServiceCategory category = new ServiceCategory();
        category.setName(request.name().trim());
        category.setDescription(request.description());
        category.setIcon(request.icon());
        return toResponse(categoryRepository.save(category));
    }

    // ─── Hàm phụ ───────────────────────────────────────────────────────────

    private CareService findActive(UUID id) {
        return serviceRepository.findByIdAndActiveTrue(id)
                .orElseThrow(() -> new ResourceNotFoundException("Service", id));
    }

    private List<CareService> lockSelection(UUID id, List<UUID> components) {
        var ids = new HashSet<UUID>();
        if (components != null) ids.addAll(components);
        if (id != null) ids.add(id);
        return ids.isEmpty() ? List.of() : serviceRepository.lockServices(ids);
    }

    private CareService activeService(UUID id, List<CareService> locked) {
        return locked.stream().filter(s -> id.equals(s.getId()) && s.isActive()).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Service", id));
    }

    private void apply(CareService service, CreateServiceRequest r, List<CareService> locked) {
        if (r.durationMinutes() % 15 != 0 || r.durationMinutes() > 210)
            throw new BusinessException("Thời lượng phải là bội số của 15 phút, tối đa 210 phút mỗi buổi.");
        boolean combo = r.categoryId() != null && categoryRepository.findById(r.categoryId())
                .orElseThrow(() -> new ResourceNotFoundException("ServiceCategory", r.categoryId()))
                .getName().toLowerCase(Locale.ROOT).contains("combo");
        boolean needsVet = r.requiresVeterinarian() == null ? service.isRequiresVeterinarian() : r.requiresVeterinarian();
        var supplied = r.includedServiceIds();
        var components = supplied == null ? Set.copyOf(service.getIncludedServiceIds()) : new HashSet<>(supplied);
        if (combo == components.isEmpty() || (supplied != null && components.size() != supplied.size())
                || (service.getId() != null && components.contains(service.getId())))
            throw new BusinessException("Chọn các dịch vụ lẻ khác nhau cho combo. Dịch vụ cơ bản không có thành phần.");
        if (combo) {
            if (CareService.repeatedWork(components) && !components.equals(service.getIncludedServiceIds()))
                throw new BusinessException("Các thành phần của combo trùng công việc. Vui lòng kiểm tra lại.");
            var children = supplied == null ? serviceRepository.findAllById(components)
                    : locked.stream().filter(c -> components.contains(c.getId())).toList();
            if (children.size() != components.size() || children.stream().anyMatch(c ->
                    !c.isActive() || !c.getIncludedServiceIds().isEmpty() || (c.isRequiresVeterinarian() && !needsVet)))
                throw new BusinessException("Thành phần phải là dịch vụ lẻ đang hoạt động, với yêu cầu nhân sự phù hợp.");
            if (service.getId() != null && serviceRepository.existsByActiveTrueAndIncludedServiceIdsContaining(service.getId()))
                throw new BusinessException("Dịch vụ đang nằm trong combo khác.");
        }
        if (needsVet && !service.isRequiresVeterinarian() && service.getId() != null
                && serviceRepository.existsByActiveTrueAndRequiresVeterinarianFalseAndIncludedServiceIdsContaining(service.getId()))
            throw new BusinessException("Hãy cập nhật yêu cầu bác sĩ cho combo chứa dịch vụ này trước.");
        if (supplied != null && !components.equals(service.performedComponents())) {
            service.getIncludedServiceIds().clear();
            service.getIncludedServiceIds().addAll(components);
        }
        service.setName(r.name().trim());
        service.setCategoryId(r.categoryId());
        service.setDescription(r.description());
        service.setBasePrice(r.basePrice());
        service.setDurationMinutes(r.durationMinutes());
        service.setRequiresVeterinarian(needsVet);
    }

    private ServiceResponse toResponse(CareService s) {
        return new ServiceResponse(s.getId(), s.getCategoryId(), s.getName(),
                s.getDescription(), s.getBasePrice(), s.getDurationMinutes(), s.isActive(),
                s.performedComponents(), s.isRequiresVeterinarian(), s.coveredServiceIds(), s.conflictingServiceIds());
    }

    private CategoryResponse toResponse(ServiceCategory c) {
        return new CategoryResponse(c.getId(), c.getName(), c.getDescription(), c.getIcon());
    }
}
