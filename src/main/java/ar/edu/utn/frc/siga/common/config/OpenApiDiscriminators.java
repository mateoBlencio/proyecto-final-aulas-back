package ar.edu.utn.frc.siga.common.config;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.type.TypeFactory;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.stereotype.Component;

/**
 * Publishes the {@code @JsonSubTypes} names as the discriminator mapping. Without it, OpenAPI assumes the value is the
 * schema name, which contradicts the property each variant declares: typed clients get an impossible type.
 */
@Component
class OpenApiDiscriminators implements ModelConverter, OpenApiCustomizer {

    private final Map<String, Map<String, String>> variantsByBase = new ConcurrentHashMap<>();

    @Override
    public Schema<?> resolve(AnnotatedType type, ModelConverterContext context, Iterator<ModelConverter> chain) {
        JavaType javaType = type.getType() == null ? null : TypeFactory.defaultInstance().constructType(type.getType());
        JsonSubTypes subTypes = javaType == null ? null : javaType.getRawClass().getDeclaredAnnotation(JsonSubTypes.class);
        if (subTypes != null) {
            Map<String, String> variants = new TreeMap<>();
            for (JsonSubTypes.Type subType : subTypes.value()) {
                variants.put(subType.name(), subType.value().getSimpleName());
            }
            variantsByBase.put(javaType.getRawClass().getSimpleName(), variants);
        }
        return chain.hasNext() ? chain.next().resolve(type, context, chain) : null;
    }

    @Override
    public void customise(OpenAPI openApi) {
        Map<String, Schema> schemas = openApi.getComponents().getSchemas();
        variantsByBase.forEach((base, variants) -> {
            Schema<?> schema = schemas.get(base);
            if (schema == null || schema.getDiscriminator() == null) {
                return;
            }
            String property = schema.getDiscriminator().getPropertyName();
            narrow(schema, property, variants.keySet().stream().toList());
            variants.forEach((value, variant) -> {
                schema.getDiscriminator().mapping(value, Components.COMPONENTS_SCHEMAS_REF + variant);
                narrow(schemas.get(variant), property, List.of(value));
            });
        });
    }

    /** Only where the schema already declares the property: the others inherit it from the base. */
    private static void narrow(Schema<?> schema, String property, List<String> values) {
        Stream<Schema> parts = Stream.concat(Stream.of(schema),
                schema.getAllOf() == null ? Stream.empty() : schema.getAllOf().stream());
        parts.map(part -> (Map<String, Schema>) part.getProperties())
                .filter(properties -> properties != null && properties.containsKey(property))
                .forEach(properties -> properties.get(property).setEnum(new ArrayList<>(values)));
    }
}
