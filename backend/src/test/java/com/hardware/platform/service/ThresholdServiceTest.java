package com.hardware.platform.service;

import com.hardware.platform.common.BizException;
import com.hardware.platform.config.AlertProperties;
import com.hardware.platform.config.RequestValidator;
import com.hardware.platform.dto.ThresholdRequest;
import com.hardware.platform.dto.ThresholdVO;
import com.hardware.platform.entity.Device;
import com.hardware.platform.mapper.DeviceMapper;
import com.hardware.platform.mapper.ThresholdMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ThresholdServiceTest {

    private static final String DEVICE = "DEV-001";
    private static final ThresholdRequest CUSTOM = new ThresholdRequest(
            BigDecimal.ZERO, BigDecimal.valueOf(30), BigDecimal.TEN, BigDecimal.valueOf(90));

    @Mock
    private ThresholdMapper mapper;
    @Mock
    private DeviceMapper devices;
    @Mock
    private AlertService alerts;

    private ThresholdService service;

    @BeforeEach
    void setUp() {
        AlertProperties defaults = new AlertProperties();
        defaults.getTemperature().setMax(BigDecimal.valueOf(32));
        service = new ThresholdService(mapper, devices, defaults, alerts);
    }

    @Test
    void shouldUseConfiguredLimitsUntilOverridden() {
        when(devices.find(DEVICE)).thenReturn(new Device());
        when(mapper.find(DEVICE)).thenReturn(null, CUSTOM);
        ThresholdVO defaults = service.get(DEVICE);
        assertThat(defaults.custom()).isFalse();
        assertThat(defaults.limits().tempMax()).isEqualByComparingTo("32");

        ThresholdVO override = service.get(DEVICE);
        assertThat(override.custom()).isTrue();
        assertThat(override.limits()).isEqualTo(CUSTOM);
        verifyNoInteractions(alerts);
    }

    @Test
    void shouldSaveAndInvalidateOnlyChangedDevice() {
        when(devices.find(DEVICE)).thenReturn(new Device());
        ThresholdVO result = service.update(DEVICE, CUSTOM);
        verify(mapper).save(DEVICE, CUSTOM);
        verify(alerts).clearState(DEVICE);
        assertThat(result.custom()).isTrue();
        assertThat(result.limits()).isEqualTo(CUSTOM);
    }

    @Test
    void shouldRestoreDefaultsAndResetDebounce() {
        when(devices.find(DEVICE)).thenReturn(new Device());
        ThresholdVO result = service.reset(DEVICE);
        verify(mapper).delete(DEVICE);
        verify(alerts).clearState(DEVICE);
        assertThat(result.custom()).isFalse();
        assertThat(result.limits().tempMax()).isEqualByComparingTo("32");
    }

    @Test
    void shouldRejectMissingDeviceBeforeChangingRules() {
        assertThrows(BizException.class, () -> service.update(DEVICE, CUSTOM));
        assertThrows(BizException.class, () -> service.reset(DEVICE));
        assertThrows(BizException.class, () -> service.get(DEVICE));
        verifyNoInteractions(mapper, alerts);
    }

    @Test
    void shouldAcceptInclusivePhysicalBounds() {
        var limits = new ThresholdRequest(BigDecimal.valueOf(-40), BigDecimal.valueOf(80),
                BigDecimal.ZERO, BigDecimal.valueOf(100));
        assertThat(new RequestValidator().validateObject(limits).getAllErrors()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "-40.01, 35, 20, 85",
            "0, 80.01, 20, 85",
            "0, 35, -0.01, 85",
            "0, 35, 20, 100.01",
            "35, 35, 20, 85",
            "0, 35, 86, 85",
            "0, 35.001, 20, 85",
            "0, 35, 20, "
    })
    void shouldRejectInvalidRules(BigDecimal tempMin, BigDecimal tempMax, BigDecimal humMin, BigDecimal humMax) {
        var limits = new ThresholdRequest(tempMin, tempMax, humMin, humMax);
        assertThat(new RequestValidator().validateObject(limits).getAllErrors()).isNotEmpty();
    }
}
