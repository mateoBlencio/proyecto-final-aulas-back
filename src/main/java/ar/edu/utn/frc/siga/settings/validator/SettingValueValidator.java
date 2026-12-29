package ar.edu.utn.frc.siga.settings.validator;

import ar.edu.utn.frc.siga.settings.config.SettingsCatalogProperties;
import ar.edu.utn.frc.siga.settings.exception.InvalidSettingValueException;
import ar.edu.utn.frc.siga.settings.model.SettingKey;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.List;

@Component
@RequiredArgsConstructor
public class SettingValueValidator {

    private final SettingsCatalogProperties catalog;

    public String validate(SettingKey key, String rawValue) {
        if (rawValue == null) {
            throw new InvalidSettingValueException("El valor de '" + key.getKey() + "' no puede ser nulo");
        }
        String value = rawValue.trim();
        return switch (key.getType()) {
            case INT -> String.valueOf(validateInt(key, value));
            case LONG -> String.valueOf(validateLong(key, value));
            case BOOLEAN -> validateBoolean(key, value);
            case TIME -> validateTime(key, value).toString();
            case ENUM -> validateEnum(key, value);
        };
    }

    /** Fin 00:00 equivale a fin de día; cualquier otro fin debe ser posterior al inicio. Sin cruce de medianoche. */
    public void validateEventHours(LocalTime start, LocalTime end) {
        if (!LocalTime.MIDNIGHT.equals(end) && !start.isBefore(end)) {
            throw new InvalidSettingValueException("La hora de inicio de la ventana horaria (" + start
                    + ") debe ser anterior a la hora de fin (" + end + ")");
        }
    }

    /** Una clase de hasta {@code twoSamplesMax} minutos lleva 2 mediciones; hasta {@code threeSamplesMax}, 3. */
    public void validateMeasurementCuts(int twoSamplesMax, int threeSamplesMax) {
        if (twoSamplesMax >= threeSamplesMax) {
            throw new InvalidSettingValueException("El máximo de minutos para 2 mediciones (" + twoSamplesMax
                    + ") debe ser menor que el máximo para 3 mediciones (" + threeSamplesMax + ")");
        }
    }

    private int validateInt(SettingKey key, String value) {
        int parsed = parse(key, value, "un entero", () -> Integer.parseInt(value));
        checkBounds(key, parsed, boundOf(catalog.min(key)), boundOf(catalog.max(key)));
        return parsed;
    }

    private long validateLong(SettingKey key, String value) {
        long parsed = parse(key, value, "un entero largo", () -> Long.parseLong(value));
        checkBounds(key, parsed, boundOf(catalog.min(key)), boundOf(catalog.max(key)));
        return parsed;
    }

    private Long boundOf(String bound) {
        return bound == null ? null : Long.parseLong(bound);
    }

    private String validateBoolean(SettingKey key, String value) {
        if (value.equalsIgnoreCase("true")) return "true";
        if (value.equalsIgnoreCase("false")) return "false";
        throw new InvalidSettingValueException(
                "El valor de '" + key.getKey() + "' debe ser 'true' o 'false', pero fue: " + value);
    }

    private String validateEnum(SettingKey key, String value) {
        List<String> options = catalog.options(key);
        if (!options.contains(value)) {
            throw new InvalidSettingValueException(
                    "El valor de '" + key.getKey() + "' debe ser uno de " + options + ", pero fue: " + value);
        }
        return value;
    }

    private LocalTime validateTime(SettingKey key, String value) {
        try {
            return LocalTime.parse(value);
        } catch (DateTimeParseException ex) {
            throw new InvalidSettingValueException(
                    "El valor de '" + key.getKey() + "' debe ser una hora válida (HH:mm), pero fue: " + value);
        }
    }

    private <T> T parse(SettingKey key, String value, String expected, NumberParser<T> parser) {
        try {
            return parser.parse();
        } catch (NumberFormatException ex) {
            throw new InvalidSettingValueException(
                    "El valor de '" + key.getKey() + "' debe ser " + expected + ", pero fue: " + value);
        }
    }

    private void checkBounds(SettingKey key, long value, Long min, Long max) {
        if (min != null && value < min) {
            throw new InvalidSettingValueException(
                    "El valor de '" + key.getKey() + "' (" + value + ") es menor que el mínimo permitido (" + min + ")");
        }
        if (max != null && value > max) {
            throw new InvalidSettingValueException(
                    "El valor de '" + key.getKey() + "' (" + value + ") es mayor que el máximo permitido (" + max + ")");
        }
    }

    @FunctionalInterface
    private interface NumberParser<T> {
        T parse();
    }
}
