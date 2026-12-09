package com.petcare.platform.medical.service;

import com.petcare.platform.common.exception.ResourceNotFoundException;
import com.petcare.platform.common.security.SecurityUtils;
import com.petcare.platform.pet.domain.Pet;
import com.petcare.platform.pet.repository.PetRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class MedicalAccessService {

    private final PetRepository petRepository;

    @Transactional(readOnly = true)
    public void requireRead(UUID userId, UUID petId) {
        Pet pet = findPet(petId);
        if (SecurityUtils.hasAnyRole("ADMIN", "OWNER")) {
            return;
        }
        if (pet.getOwnerId().equals(userId)) {
            return;
        }
        throw new ResourceNotFoundException("Pet", petId);
    }

    @Transactional(readOnly = true)
    public void requireWrite(UUID userId, UUID petId) {
        findPet(petId);
        if (SecurityUtils.hasAnyRole("ADMIN", "OWNER")) {
            return;
        }
        throw new ResourceNotFoundException("Pet", petId);
    }

    private Pet findPet(UUID petId) {
        return petRepository.findByIdAndActiveTrue(petId)
                .orElseThrow(() -> new ResourceNotFoundException("Pet", petId));
    }
}