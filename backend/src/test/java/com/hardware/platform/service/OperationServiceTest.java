package com.hardware.platform.service;

import com.hardware.platform.dto.OperationVO;
import com.hardware.platform.mapper.OperationMapper;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OperationServiceTest {

    private final Clock clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);
    private final OperationMapper mapper = mock(OperationMapper.class);
    private final OperationService operations = new OperationService(mapper, clock);

    @Test
    void respectsSchemaAndReturnsMostRecentOperations() {
        OperationVO expected = new OperationVO("admin", "登录", "a".repeat(512), 200, LocalDateTime.now(clock));
        operations.record("admin", "登录", "a".repeat(513), 200);
        verify(mapper).insert(expected);
        when(mapper.latest(50)).thenReturn(List.of(expected));
        assertThat(operations.latest()).containsExactly(expected);
        operations.checkSchema();
        verify(mapper).checkSchema();
    }

    @Test
    void auditFailureDoesNotInvalidateBusinessResult() {
        doThrow(new IllegalStateException()).when(mapper).insert(any());
        assertThatCode(() -> operations.record("admin", "新增设备", "/api/devices", 200))
                .doesNotThrowAnyException();
    }
}
