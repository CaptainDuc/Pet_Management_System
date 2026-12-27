package com.petcare.platform.common.exception;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

class WorkerConflictTest {
    @Test
    void translatesOnlyTheRunningWorkerConstraint() {
        var advice = new GlobalExceptionHandler();
        var cause = new org.hibernate.exception.ConstraintViolationException(
                "constraint", new SQLException(), "uq_booking_items_running_staff");
        var response = advice.handleDataIntegrity(new DataIntegrityViolationException("batch", cause));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().message()).isEqualTo(ErrorCode.WORKER_BUSY.getDefaultMessage());
        var duplicate = advice.handleDuplicateKey(new DuplicateKeyException("insert",
                new SQLException("duplicate key value violates unique constraint \"uq_booking_items_running_staff\"")));
        assertThat(duplicate.getBody().message()).isEqualTo(response.getBody().message());
        var other = advice.handleDataIntegrity(new DataIntegrityViolationException("constraint \"uq_other\""));
        assertThat(other.getBody().message()).isEqualTo(ErrorCode.DATA_INTEGRITY_VIOLATION.getDefaultMessage());
    }
}
