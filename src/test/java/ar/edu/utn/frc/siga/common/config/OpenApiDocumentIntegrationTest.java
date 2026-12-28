package ar.edu.utn.frc.siga.common.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestStatus;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestType;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@TestPropertySource(properties = "springdoc.api-docs.enabled=true")
@DisplayName("Documento OpenAPI (integración)")
class OpenApiDocumentIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ObjectMapper objectMapper;

    private JsonNode schemas;

    @BeforeEach
    void readDocument() throws Exception {
        schemas = objectMapper.readTree(mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray()).get("components").get("schemas");
    }

    @Test
    @DisplayName("cada variante de un evento declara un solo valor de type, el mismo que usa el discriminador")
    void eventVariantsDeclareOneType() {
        for (String base : List.of("AcademicEventResponseDto", "EventHistorySnapshotDto")) {
            JsonNode mapping = schemas.get(base).get("discriminator").get("mapping");
            assertThat(mapping.propertyNames()).containsExactlyInAnyOrder("RECURRING", "UNIQUE_EVENT");
            assertThat(strings(schemas.get(base).get("properties").get("type").get("enum")))
                    .containsExactlyInAnyOrder("RECURRING", "UNIQUE_EVENT");
        }
        assertThat(typeOf("RecurringEventResponseDto")).containsExactly("RECURRING");
        assertThat(typeOf("UniqueEventResponseDto")).containsExactly("UNIQUE_EVENT");
        assertThat(typeOf("RecurringEventHistorySnapshotDto")).containsExactly("RECURRING");
        assertThat(typeOf("UniqueEventHistorySnapshotDto")).containsExactly("UNIQUE_EVENT");
    }

    @Test
    @DisplayName("todo discriminador apunta a esquemas que existen y ninguna variante contradice su valor")
    void everyDiscriminatorIsConsistent() {
        List<String> bases = schemas.propertyNames().stream()
                .filter(name -> schemas.get(name).has("discriminator")).toList();
        assertThat(bases).contains("AcademicEventResponseDto", "AllocationConflictDto", "OccurrenceIssueDto",
                "CreateRoomRequestDto");
        for (String base : bases) {
            JsonNode mapping = schemas.get(base).get("discriminator").get("mapping");
            assertThat(mapping).as(base).isNotNull();
            for (String value : mapping.propertyNames()) {
                String variant = mapping.get(value).asString().replace("#/components/schemas/", "");
                assertThat(schemas.has(variant)).as(variant).isTrue();
                assertThat(typeOf(variant)).as(variant).isIn(List.of(), List.of(value));
            }
        }
    }

    @Test
    @DisplayName("el tablero declara como enum el motivo de liberación y el estado y el tipo de los pedidos")
    void dashboardDeclaresEnums() {
        assertThat(property("ReleasedHoursDto", "reason")).containsExactly("VIRTUAL_CLASS", "CANCELLED", "OTHER");
        assertThat(property("RequestStatusCountDto", "status")).containsExactlyInAnyOrderElementsOf(Stream.concat(
                Stream.of(RoomRequestStatus.values()).map(Enum::name), Stream.of("EXPIRED")).toList());
        assertThat(property("RequestTypeCountDto", "type")).containsExactlyInAnyOrderElementsOf(
                Stream.of(RoomRequestType.values()).map(Enum::name).toList());
    }

    private List<String> property(String schema, String name) {
        return strings(schemas.get(schema).get("properties").get(name).get("enum"));
    }

    /** Values of {@code type} in the variant's own part; empty if it only inherits it. */
    private List<String> typeOf(String schema) {
        List<String> values = new ArrayList<>();
        for (JsonNode part : schemas.get(schema).get("allOf")) {
            if (part.path("properties").has("type")) {
                values.addAll(strings(part.get("properties").get("type").get("enum")));
            }
        }
        return values;
    }

    private static List<String> strings(JsonNode array) {
        List<String> values = new ArrayList<>();
        if (array != null) {
            array.forEach(value -> values.add(value.asString()));
        }
        return values;
    }
}
