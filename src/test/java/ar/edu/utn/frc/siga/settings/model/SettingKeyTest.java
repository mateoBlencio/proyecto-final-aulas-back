package ar.edu.utn.frc.siga.settings.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("SettingKey")
class SettingKeyTest {

    @ParameterizedTest
    @EnumSource(SettingKey.class)
    @DisplayName("toda constante tiene label no vacío, distinto de su clave técnica y de su nombre de constante")
    void everyConstantHasReadableLabel(SettingKey key) {
        assertThat(key.getLabel()).isNotBlank().isNotEqualTo(key.getKey()).isNotEqualTo(key.name());
    }

    @Test
    @DisplayName("no hay dos constantes con el mismo label: el registro no distinguiría una configuración de otra")
    void labelsAreUnique() {
        Set<String> labels = Arrays.stream(SettingKey.values()).map(SettingKey::getLabel)
                .collect(Collectors.toSet());

        assertThat(labels).hasSize(SettingKey.values().length);
    }

    @ParameterizedTest
    @CsvSource({
            "OCCUPANCY_MEASUREMENT_MARGIN_MINUTES, occupancy.measurement.marginMinutes",
            "OCCUPANCY_MEASUREMENT_TWO_SAMPLES_MAX_MINUTES, occupancy.measurement.twoSamplesMaxMinutes",
            "OCCUPANCY_MEASUREMENT_THREE_SAMPLES_MAX_MINUTES, occupancy.measurement.threeSamplesMaxMinutes",
            "OCCUPANCY_MEASUREMENT_SAMPLES, occupancy.measurement.samples",
            "OCCUPANCY_MEASUREMENT_RETRY_MINUTES, occupancy.measurement.retryMinutes"})
    @DisplayName("las claves de medición de asistencia son INT, SAFE y de la categoría occupancy")
    void measurementKeysAreSafeIntsInOccupancy(SettingKey key, String expectedKey) {
        assertThat(key.getKey()).isEqualTo(expectedKey);
        assertThat(key.getType()).isEqualTo(SettingType.INT);
        assertThat(key.getRisk()).isEqualTo(RiskLevel.SAFE);
        assertThat(key.getCategory()).isEqualTo("occupancy");
        assertThat(key.getWarning()).isNull();
    }
}
