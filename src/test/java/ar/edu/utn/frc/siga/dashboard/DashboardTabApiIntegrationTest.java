package ar.edu.utn.frc.siga.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.siga.academic.model.AcademicPeriod;
import ar.edu.utn.frc.siga.academic.model.TermType;
import ar.edu.utn.frc.siga.academic.repository.AcademicPeriodRepository;
import ar.edu.utn.frc.siga.allocation.model.Allocation;
import ar.edu.utn.frc.siga.allocation.model.AllocationSource;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestItem;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestStatus;
import ar.edu.utn.frc.siga.roomrequest.repository.RoomRequestItemRepository;
import ar.edu.utn.frc.siga.space.model.Building;
import ar.edu.utn.frc.siga.space.model.Classroom;
import ar.edu.utn.frc.siga.testsupport.IntegrationTestData;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;

/**
 * Today is Wednesday 3600-05-10; no other test uses years 3599 and 3600. The ANUAL 3600 runs 03-01 to 11-30 with the
 * recess 07-05 to 07-17, and 3599 has none, so it falls back to the default dates.
 */
@Import({IntegrationTestData.class, DashboardTabApiIntegrationTest.FixedClockConfig.class})
@DisplayName("Dashboard - pestañas (integración)")
class DashboardTabApiIntegrationTest extends DashboardIntegrationSupport {

    private static final ZoneId ZONE = ZoneId.systemDefault();
    private static final LocalDate TODAY = LocalDate.of(3600, 5, 10);
    private static final LocalDate MONDAY = LocalDate.of(3600, 5, 8);
    private static final String OCCUPANCY = "/v1/dashboard/occupancy";
    private static final String CLASSROOM = "/v1/dashboard/occupancy/classrooms/";
    private static final String ALLOCATIONS = "/v1/dashboard/allocations";
    private static final String REQUESTS = "/v1/dashboard/room-requests/summary";

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(TODAY.atTime(12, 0).atZone(ZONE).toInstant(), ZONE);
        }
    }

    @Autowired
    private AcademicPeriodRepository periodRepository;
    @Autowired
    private RoomRequestItemRepository itemRepository;

    private Building building;

    @BeforeEach
    void setUp() {
        AcademicPeriod annual = testData.periodoAcademico(3600, TermType.ANUAL);
        annual.setRecessStart(LocalDate.of(3600, 7, 5));
        annual.setRecessEnd(LocalDate.of(3600, 7, 17));
        periodRepository.save(annual);
        building = building();
    }

    @Override
    protected IntegrationTestData.SubjectAndCommission sc() {
        if (subjectAndCommission == null) {
            var plan = testData.planDeEstudio((int) IntegrationTestData.nextSeq(),
                    testData.especialidad((int) IntegrationTestData.nextSeq()));
            var subject = testData.materia((int) IntegrationTestData.nextSeq(), "Materia-IT", plan,
                    TermType.ANUAL.getLabel());
            AcademicPeriod wide = testData.periodoAcademico(3599, TermType.PRIMER_CUATRIMESTRE);
            wide.setStartDate(LocalDate.of(2000, 1, 1));
            wide.setEndDate(LocalDate.of(3600, 12, 31));
            wide = periodRepository.save(wide);
            var commission = testData.comision("TAB-" + IntegrationTestData.nextSeq(), wide);
            testData.materiaComision(subject, commission, 30);
            subjectAndCommission = new IntegrationTestData.SubjectAndCommission(subject.getId(), commission.getId());
        }
        return subjectAndCommission;
    }

    private String id(Building b) {
        return b.getId().toString();
    }

    private static Instant at(LocalDateTime local) {
        return local.atZone(ZONE).toInstant();
    }

    private static LocalDateTime may(int day, int hour) {
        return LocalDateTime.of(3600, 5, day, hour, 0);
    }

    private void change(Long eventId, Classroom from, Classroom to, String role, LocalDateTime when, String operation) {
        jdbc.update("INSERT INTO cambio_aula (operacion_id, id_evento_academico, id_aula_desde, id_aula_hasta, usuario, "
                        + "rol_autor, ocurrido_en) VALUES (?, ?, ?, ?, 'x@frc.utn.edu.ar', ?, ?)",
                operation, eventId, from.getId(), to.getId(), role, when.atZone(ZONE).toOffsetDateTime());
    }

    private void change(Long eventId, Classroom from, Classroom to, String role, LocalDateTime when) {
        change(eventId, from, to, role, when, UUID.randomUUID().toString());
    }

    private void release(Placed placed, Classroom room, String reason) {
        jdbc.update("DELETE FROM asignacion_aula WHERE id_asignacion = ?", placed.allocationId());
        jdbc.update("UPDATE ocurrencia SET estado = 'ROOM_RELEASED', motivo_liberacion = ?, id_aula_anterior = ? "
                + "WHERE id_ocurrencia = ?", reason, room.getId(), placed.occurrenceId());
    }

    private Long requested(LocalDateTime when, RoomRequestStatus status, Building derivedTo) {
        Long itemId = item(status, derivedTo == null ? null : derivedTo.getId(), null, null);
        createdAt(itemId, when);
        return itemId;
    }

    private void step(Long itemId, Consumer<RoomRequestItem> change) {
        RoomRequestItem found = itemRepository.findWithRequestById(itemId).orElseThrow();
        change.accept(found);
        itemRepository.saveAndFlush(found);
    }

    private static JsonNode byKey(JsonNode array, String field, String value) {
        for (JsonNode node : array) {
            if (value.equals(node.get(field).asString())) {
                return node;
            }
        }
        throw new AssertionError(field + " " + value + " not in " + array);
    }

    @Test
    @DisplayName("DSH-RN-01: ocupación, lugares usados y conflictos por edificio y por aula")
    void occupancyByRoom() throws Exception {
        Classroom big = room(building, 40);
        Classroom small = room(building, 10);
        allocated(big, MONDAY, bandStart(), 120, 20);
        allocated(small, MONDAY, bandStart(), 60, 25);
        allocated(big, MONDAY.with(java.time.DayOfWeek.SUNDAY), bandStart(), 600, 40);

        JsonNode root = getJson(mockMvc, OCCUPANCY, "type", "WEEK", "buildingId", id(building));

        long available = 2 * 6 * bandMinutes();
        assertThat(root.at("/period/from").asString()).isEqualTo("3600-05-08");
        assertThat(root.at("/period/to").asString()).isEqualTo("3600-05-13");
        assertThat(root.at("/summary/occupiedHours").asDouble()).isEqualTo(3.0);
        assertThat(root.at("/summary/availableHours").asDouble()).isEqualTo(available / 60.0);
        assertThat(root.at("/summary/freeHours").asDouble()).isEqualTo(available / 60.0 - 3);
        assertThat(root.at("/summary/classrooms").asInt()).isEqualTo(2);

        JsonNode bigRow = byId(root.get("classrooms"), "id", big.getId());
        assertThat(bigRow.get("seatUsagePercent").asDouble()).isEqualTo(50.0);
        assertThat(bigRow.get("conflictClasses").asInt()).isZero();
        assertThat(bigRow.get("freeHours").asDouble()).isEqualTo(6 * bandMinutes() / 60.0 - 2);
        JsonNode smallRow = byId(root.get("classrooms"), "id", small.getId());
        assertThat(smallRow.get("seatUsagePercent").asDouble()).isEqualTo(100.0);
        assertThat(smallRow.get("conflictClasses").asInt()).isEqualTo(1);

        JsonNode row = byId(root.get("buildings"), "id", building.getId());
        assertThat(row.get("seatUsagePercent").asDouble()).isEqualTo(60.0);
        assertThat(row.get("conflictClasses").asInt()).isEqualTo(1);
        assertThat(root.get("buildings").size()).as("siguen viniendo todos los edificios").isGreaterThan(1);
    }

    @Test
    @DisplayName("DSH-RN-01: una clase en dos aulas reparte sus inscriptos y cuenta como un solo conflicto")
    void classInTwoRooms() throws Exception {
        Classroom first = room(building, 30);
        Classroom second = room(building, 10);
        Placed placed = allocated(first, MONDAY, bandStart(), 60, 60);
        Long mirror = jdbc.queryForObject("INSERT INTO ocurrencia (id_evento_academico, fecha, estado, orden_aula, "
                + "id_ocurrencia_principal) SELECT id_evento_academico, fecha, estado, 2, id_ocurrencia FROM ocurrencia "
                + "WHERE id_ocurrencia = ? RETURNING id_ocurrencia", Long.class, placed.occurrenceId());
        allocationRepository.save(Allocation.builder().occurrenceId(mirror).classroomId(second.getId())
                .source(AllocationSource.MANUAL).build());

        JsonNode row = byId(getJson(mockMvc, OCCUPANCY, "type", "WEEK").get("buildings"), "id", building.getId());

        assertThat(row.get("seatUsagePercent").asDouble()).isEqualTo(100.0);
        assertThat(row.get("conflictClasses").asInt()).isEqualTo(1);
        JsonNode may = byKey(getJson(mockMvc, ALLOCATIONS, "buildingId", id(building)).at("/status/buckets"),
                "key", "3600-05");
        assertThat(may.get("allocated").asInt()).isEqualTo(1);
        assertThat(may.get("overcrowded").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("DSH-RN-01: el período se compara con el del año anterior cortado a la misma fecha")
    void previousPeriodCutAtTheSameDate() throws Exception {
        Classroom room = room(building, 40);
        MockMvc auxiliar = auxiliarOf(building);
        allocated(room, LocalDate.of(3599, 5, 11), bandStart(), 60, 20);
        assertThat(getJson(auxiliar, OCCUPANCY).get("comparison").isNull())
                .as("la única clase del año anterior es posterior al corte").isTrue();

        allocated(room, LocalDate.of(3599, 5, 10), bandStart(), 60, 20);
        JsonNode comparison = getJson(auxiliar, OCCUPANCY).get("comparison");

        assertThat(comparison.get("kind").asString()).isEqualTo("PREVIOUS_PERIOD");
        assertThat(comparison.get("to").asString()).isEqualTo("3599-05-10");
        assertThat(comparison.get("hourlyProfile").get(0).get("percent").asDouble()).isPositive();
        assertThat(getJson(mockMvc, OCCUPANCY, "type", "LAST_YEARS", "years", "2").get("comparison").isNull()).isTrue();
        assertThat(getJson(mockMvc, OCCUPANCY, "buildingId", id(building)).at("/comparison/kind").asString())
                .isEqualTo("CAMPUS");
    }

    @Test
    @DisplayName("DSH-RN-03: el auxiliar con un solo edificio lo recibe elegido y no puede pedir otro")
    void auxiliarScope() throws Exception {
        Building other = building();
        Classroom foreign = room(other, 20);
        MockMvc auxiliar = auxiliarOf(building);

        JsonNode root = getJson(auxiliar, OCCUPANCY);
        assertThat(root.get("buildingId").asLong()).isEqualTo(building.getId());
        assertThat(root.get("buildings").size()).isEqualTo(1);
        for (String path : new String[] {OCCUPANCY, ALLOCATIONS, REQUESTS}) {
            auxiliar.perform(get(path).param("buildingId", id(other))).andExpect(status().isForbidden());
            userWithoutRoles().perform(get(path)).andExpect(status().isForbidden());
            mockMvc.perform(get(path).param("buildingId", "999999999")).andExpect(status().isNotFound());
        }
        auxiliar.perform(get(CLASSROOM + foreign.getId())).andExpect(status().isForbidden());
        mockMvc.perform(get(CLASSROOM + "999999999")).andExpect(status().isNotFound());
        mockMvc.perform(get(OCCUPANCY).param("type", "ACADEMIC_YEAR").param("year", "3601"))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    @DisplayName("DSH-RN-01: el detalle del aula da la ocupación por día y sus clases")
    void classroomDetail() throws Exception {
        Classroom room = room(building, 40);
        Placed monday = allocated(room, MONDAY, bandStart(), 90, 33);
        allocated(room(building, 40), MONDAY, bandStart(), 90, 33);

        JsonNode root = getJson(auxiliarOf(building), CLASSROOM + room.getId(), "type", "WEEK");

        assertThat(root.get("occupancyByWeekday").size()).isEqualTo(6);
        JsonNode first = root.get("occupancyByWeekday").get(0);
        assertThat(first.get("dayOfWeek").asString()).isEqualTo("MONDAY");
        assertThat(first.get("percent").asDouble()).isEqualTo(Math.round(1000.0 * 90 / bandMinutes()) / 10.0);
        assertThat(root.get("occupancyByWeekday").get(1).get("percent").asDouble()).isZero();
        assertThat(root.get("classCount").asInt()).isEqualTo(1);
        JsonNode clazz = root.get("classes").get(0);
        assertThat(clazz.get("eventId").asLong()).isEqualTo(monday.eventId());
        assertThat(clazz.get("label").asString()).startsWith("Materia-IT").contains(" · TAB-");
        assertThat(clazz.get("startTime").asString()).isEqualTo(
                bandStart().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")));
        assertThat(clazz.get("enrolled").asInt()).isEqualTo(33);
        assertThat(clazz.get("date").isNull()).isTrue();
    }

    @Test
    @DisplayName("DSH-RN-04: gestión de la semana, siete días desde hoy sin mirar el período")
    void nextDays() throws Exception {
        Classroom room = room(building, 10);
        allocated(room, TODAY, bandStart(), 60, 30);
        allocated(room, TODAY.plusDays(1), bandStart(), 60, 5);
        allocated(room, TODAY.plusDays(1), bandStart(), 60, 5);
        item(RoomRequestStatus.DERIVED_TO_BUILDING, building.getId(), TODAY, LocalTime.of(10, 0));
        item(RoomRequestStatus.NOTIFIED, building.getId(), TODAY, LocalTime.of(10, 0));
        long before = getJson(mockMvc, ALLOCATIONS).at("/week/days/0/unallocated").asLong();
        unallocated(TODAY, bandStart(), 60, 10);

        JsonNode week = getJson(mockMvc, ALLOCATIONS, "type", "LAST_YEARS", "years", "1", "buildingId", id(building))
                .get("week");
        assertThat(week.get("from").asString()).isEqualTo("3600-05-10");
        assertThat(week.get("to").asString()).isEqualTo("3600-05-16");
        assertThat(week.get("availableDays").asInt()).isEqualTo(6);
        JsonNode today = week.get("days").get(0);
        assertThat(today.get("overcrowded").asInt()).isEqualTo(1);
        assertThat(today.get("roomRequests").asInt()).isEqualTo(1);
        assertThat(today.get("unallocated").isNull()).as("una clase sin aula no tiene edificio").isTrue();
        assertThat(week.get("days").get(1).get("overlapping").asInt()).isEqualTo(2);
        assertThat(week.get("days").get(4).get("date").asString()).as("domingo").isEqualTo("3600-05-14");
        assertThat(week.get("days").get(4).get("excluded").asBoolean()).isTrue();
        assertThat(getJson(mockMvc, ALLOCATIONS).at("/week/days/0/unallocated").asLong()).isEqualTo(before + 1);
    }

    @Test
    @DisplayName("DSH-RN-04: el estado va por mes, los meses que no empezaron vienen vacíos y el total suma los meses")
    void statusByMonth() throws Exception {
        Classroom room = room(building, 40);
        allocated(room, LocalDate.of(3600, 4, 5), bandStart(), 60, 35);
        allocated(room, MONDAY, bandStart(), 60, 2);
        allocated(room, TODAY.plusDays(2), bandStart(), 60, 35);

        JsonNode status = getJson(auxiliarOf(building), ALLOCATIONS, "type", "ACADEMIC_YEAR").get("status");

        assertThat(status.get("granularity").asString()).isEqualTo("MONTH");
        assertThat(status.get("buckets").size()).isEqualTo(9);
        JsonNode april = byKey(status.get("buckets"), "key", "3600-04");
        assertThat(april.get("adequate").asInt()).isEqualTo(1);
        assertThat(april.get("partial").asBoolean()).isFalse();
        JsonNode may = byKey(status.get("buckets"), "key", "3600-05");
        assertThat(may.get("allocated").asInt()).as("solo hasta hoy").isEqualTo(1);
        assertThat(may.get("underusedPercent").asDouble()).isEqualTo(100.0);
        assertThat(may.get("partial").asBoolean()).isTrue();
        assertThat(may.get("unallocated").isNull()).isTrue();
        JsonNode june = byKey(status.get("buckets"), "key", "3600-06");
        assertThat(june.get("future").asBoolean()).isTrue();
        assertThat(june.get("allocated").isNull()).isTrue();
        assertThat(status.at("/total/allocated").asInt()).isEqualTo(2);
        assertThat(status.at("/total/adequatePercent").asDouble()).isEqualTo(50.0);
    }

    @Test
    @DisplayName("DSH-RN-04: LAST_YEARS agrupa por año académico y WEEK trae un solo tramo")
    void otherGranularities() throws Exception {
        JsonNode years = getJson(mockMvc, ALLOCATIONS, "type", "LAST_YEARS", "years", "2").get("status");
        assertThat(years.get("granularity").asString()).isEqualTo("YEAR");
        assertThat(years.get("buckets").get(0).get("key").asString()).isEqualTo("3599");
        assertThat(years.get("buckets").get(1).get("to").asString()).isEqualTo("3600-11-30");
        JsonNode week = getJson(mockMvc, ALLOCATIONS, "type", "WEEK", "weekOf", "3600-05-18").get("status");
        assertThat(week.get("buckets").size()).isEqualTo(1);
        assertThat(week.get("buckets").get(0).get("from").asString()).isEqualTo("3600-05-15");
    }

    @Test
    @DisplayName("DSH-RN-05: cambios de aula por operación, por mes y rol, por clase, y pedidos de esas clases")
    void roomChanges() throws Exception {
        Classroom a = room(building, 40);
        Classroom b = room(building, 40);
        Building other = building();
        Classroom outside = room(other, 40);
        Long often = allocated(a, MONDAY, bandStart(), 60, 20).eventId();
        Long once = allocated(b, MONDAY, bandStart(), 60, 20).eventId();
        String bulk = UUID.randomUUID().toString();
        change(often, a, b, "ADMINISTRADOR", may(2, 10), bulk);
        change(often, b, a, "ADMINISTRADOR", may(2, 10), bulk);
        change(often, a, b, "AUXILIAR_AULICO", may(10, 23));
        change(often, a, outside, "AUXILIAR_AULICO", LocalDateTime.of(3600, 4, 30, 23, 30));
        change(once, b, a, "AUXILIAR_AULICO", may(3, 10));
        change(once, outside, room(other, 40), "AUXILIAR_AULICO", may(3, 11));
        change(once, b, a, "AUXILIAR_AULICO", may(11, 1));
        Long itemId = requested(may(3, 9), RoomRequestStatus.DERIVED_TO_BUILDING, building);
        jdbc.update("UPDATE solicitud_aula_item SET id_evento_recurrente = ? WHERE id_item = ?", often, itemId);

        JsonNode changes = getJson(mockMvc, ALLOCATIONS, "buildingId", id(building)).get("roomChanges");

        assertThat(changes.get("total").asInt()).isEqualTo(4);
        assertThat(changes.get("classes").asInt()).isEqualTo(2);
        assertThat(changes.get("since").isNull()).isTrue();
        JsonNode may = byKey(changes.get("buckets"), "key", "3600-05");
        assertThat(may.get("total").asInt()).isEqualTo(3);
        assertThat(may.get("administrator").asInt()).isEqualTo(1);
        assertThat(may.get("assistant").asInt()).isEqualTo(2);
        assertThat(byKey(changes.get("buckets"), "key", "3600-04").get("total").asInt()).isEqualTo(1);
        assertThat(byKey(changes.get("buckets"), "key", "3600-06").get("total").isNull()).isTrue();
        assertThat(changes.at("/distribution/0/changedClasses").asInt()).isEqualTo(1);
        assertThat(changes.at("/distribution/2/changedClasses").asInt()).isEqualTo(1);
        assertThat(changes.at("/distribution/0/requestedClasses").asInt()).isEqualTo(1);
        assertThat(changes.get("top").size()).as("con un solo cambio no entra").isEqualTo(1);
        assertThat(changes.at("/top/0/eventId").asLong()).isEqualTo(often);
        assertThat(changes.at("/top/0/changes").asInt()).isEqualTo(3);
        assertThat(changes.at("/top/0/requests").asInt()).isEqualTo(1);
        assertThat(changes.at("/top/0/course").asString()).startsWith("TAB-");
    }

    @Test
    @DisplayName("DSH-RN-05: si se archivó auditoría, los meses anteriores a los datos vienen vacíos")
    void roomChangesSince() throws Exception {
        jdbc.update("UPDATE cambio_aula_reconstruccion SET completo_desde = '3600-04-10'");
        try {
            JsonNode changes = getJson(mockMvc, ALLOCATIONS, "buildingId", id(building)).get("roomChanges");
            assertThat(changes.get("since").asString()).isEqualTo("3600-04-10");
            assertThat(byKey(changes.get("buckets"), "key", "3600-03").get("total").isNull()).isTrue();
            assertThat(byKey(changes.get("buckets"), "key", "3600-04").get("total").asInt()).isZero();
        } finally {
            jdbc.update("UPDATE cambio_aula_reconstruccion SET completo_desde = NULL");
        }
    }

    @Test
    @DisplayName("DSH-RN-06: horas liberadas por motivo y cuántas volvió a usar otra clase")
    void releases() throws Exception {
        Classroom room = room(building, 40);
        Placed virtual = allocated(room, MONDAY, bandStart(), 120, 20);
        release(virtual, room, "VIRTUAL_CLASS");
        allocated(room, MONDAY, bandStart().plusMinutes(90), 60, 20);
        Placed cancelled = allocated(room, MONDAY.plusDays(1), bandStart(), 60, 20);
        release(cancelled, room, "CANCELLED");
        Placed deactivated = allocated(room, MONDAY.plusDays(1), bandStart(), 60, 20);
        release(deactivated, room, "CLASSROOM_DEACTIVATED");

        JsonNode releases = getJson(auxiliarOf(building), ALLOCATIONS).get("releases");

        assertThat(releases.size()).isEqualTo(3);
        assertThat(byKey(releases, "reason", "VIRTUAL_CLASS").get("hours").asDouble()).isEqualTo(2.0);
        assertThat(byKey(releases, "reason", "VIRTUAL_CLASS").get("reusedHours").asDouble()).isEqualTo(0.5);
        assertThat(byKey(releases, "reason", "CANCELLED").get("hours").asDouble()).isEqualTo(1.0);
        assertThat(byKey(releases, "reason", "CANCELLED").get("reusedHours").asDouble()).isZero();
        assertThat(byKey(releases, "reason", "OTHER").get("hours").asDouble()).isZero();
    }

    @Test
    @DisplayName("DSH-RN-02: los pedidos recibidos en el período, por estado y edificio, con la parte de cada demora")
    void requestsReceived() throws Exception {
        Long resolved = requested(may(1, 0), RoomRequestStatus.RESOLVED, building);
        resolve(resolved, at(may(2, 12)).atZone(ZONE).toOffsetDateTime(), at(may(5, 0)).atZone(ZONE).toOffsetDateTime());
        requested(may(6, 11), RoomRequestStatus.DERIVED_TO_BUILDING, building);
        Long expired = requested(may(10, 23), RoomRequestStatus.CANCELLED, building);
        cancel(expired, "SISTEMA", at(may(10, 23)).atZone(ZONE).toOffsetDateTime());
        Long cancelled = requested(may(4, 0), RoomRequestStatus.CANCELLED, building);
        cancel(cancelled, "someone@frc.utn.edu.ar", at(may(4, 1)).atZone(ZONE).toOffsetDateTime());
        requested(may(11, 0), RoomRequestStatus.DERIVED_TO_BUILDING, building);
        Long byRoom = requested(may(7, 0), RoomRequestStatus.IN_EVALUATION, null);
        jdbc.update("INSERT INTO solicitud_item_asignacion (id_item, id_ocurrencia, id_aula, orden) VALUES (?, ?, ?, 1)",
                byRoom, unallocated(MONDAY, bandStart(), 60, 10).occurrenceId(), room(building, 20).getId());

        JsonNode root = getJson(auxiliarOf(building), REQUESTS);

        assertThat(root.get("received").asInt()).isEqualTo(5);
        assertThat(root.get("pending").asInt()).isEqualTo(2);
        assertThat(root.get("closed").asInt()).isEqualTo(3);
        assertThat(byKey(root.get("byStatus"), "status", "EXPIRED").get("count").asInt()).isEqualTo(1);
        assertThat(byKey(root.get("byStatus"), "status", "CANCELLED").get("count").asInt()).isEqualTo(1);
        assertThat(root.get("byStatus").size()).as("sin NEW").isEqualTo(6);
        assertThat(root.at("/resolution/count").asInt()).isEqualTo(1);
        assertThat(root.at("/resolution/averageDays").asDouble()).isEqualTo(4.0);
        assertThat(root.at("/resolution/averageDaysToNotify").asDouble()).isEqualTo(1.5);
        assertThat(root.at("/resolution/averageDaysToAnswer").asDouble()).isEqualTo(2.5);
        JsonNode type = byKey(root.get("byType"), "type", "ONE_TIME_ROOM_CHANGE");
        assertThat(type.get("received").asInt()).isEqualTo(5);
        assertThat(type.get("averageDays").asDouble()).isEqualTo(4.0);
        assertThat(byKey(root.get("byType"), "type", "FINAL_EXAM").get("averageDays").isNull()).isTrue();
        assertThat(root.get("byBuilding").size()).isEqualTo(1);
        JsonNode row = root.get("byBuilding").get(0);
        assertThat(row.get("pending").asInt()).isEqualTo(2);
        assertThat(row.get("oldestPendingDays").asInt()).isEqualTo(4);
        assertThat(row.get("resolved").asInt()).isEqualTo(1);
        assertThat(row.get("expired").asInt()).isEqualTo(1);
        JsonNode year = byKey(root.get("byYear"), "year", "3600");
        assertThat(year.get("resolved").asInt()).isEqualTo(1);
        assertThat(year.get("expired").asInt()).isEqualTo(1);
        assertThat(root.get("byYear").size()).isEqualTo(3);
    }

    @Test
    @DisplayName("DSH-RN-02: en el campus los totales cierran con el estado, el tipo y el edificio")
    void campusTotalsAddUp() throws Exception {
        requested(may(6, 0), RoomRequestStatus.NEW, null);
        requested(may(6, 0), RoomRequestStatus.DERIVED_TO_BUILDING, building);
        Building closed = building();
        requested(may(6, 0), RoomRequestStatus.DERIVED_TO_BUILDING, closed);
        deactivateBuilding(closed);

        JsonNode root = getJson(mockMvc, REQUESTS);

        assertThat(sum(root.get("byStatus"), "count")).isEqualTo(root.get("received").asInt());
        assertThat(sum(root.get("byType"), "received")).isEqualTo(root.get("received").asInt());
        assertThat(sum(root.get("byBuilding"), "pending")).isEqualTo(root.get("pending").asInt());
        JsonNode last = root.get("byBuilding").get(root.get("byBuilding").size() - 1);
        assertThat(last.get("buildingId").isNull()).isTrue();
        assertThat(last.get("pending").asInt()).isGreaterThanOrEqualTo(2);
        assertThat(byKey(root.get("byStatus"), "status", "NEW").get("count").asInt()).isPositive();
    }

    private static int sum(JsonNode rows, String field) {
        int total = 0;
        for (JsonNode row : rows) {
            total += row.get(field).asInt();
        }
        return total;
    }

    @Test
    @DisplayName("DSH-RN-02: respuestas a la propuesta y vueltas de la derivación, desde la auditoría del pedido")
    void requestsHistory() throws Exception {
        Instant now = at(may(9, 9));
        Long reopened = requested(may(8, 9), RoomRequestStatus.NEW, null);
        step(reopened, i -> i.deriveTo(building.getId(), "a@frc.utn.edu.ar", now));
        step(reopened, i -> i.notifyTeacher("a@frc.utn.edu.ar", now, now));
        step(reopened, i -> i.reopen("no me sirve", "a@frc.utn.edu.ar", now));
        step(reopened, i -> i.notifyTeacher("a@frc.utn.edu.ar", now, now));
        step(reopened, i -> i.accept("SISTEMA", now));
        Long confirmed = requested(may(8, 9), RoomRequestStatus.NEW, null);
        step(confirmed, i -> i.deriveTo(building.getId(), "a@frc.utn.edu.ar", now));
        step(confirmed, i -> i.returnFromBuilding("no es nuestro"));
        step(confirmed, i -> i.deriveTo(building.getId(), "a@frc.utn.edu.ar", now));
        step(confirmed, i -> i.notifyTeacher("a@frc.utn.edu.ar", now, now));
        step(confirmed, i -> i.accept("b@frc.utn.edu.ar", now));
        Long taken = requested(may(8, 9), RoomRequestStatus.NEW, null);
        step(taken, i -> i.deriveTo(building.getId(), "a@frc.utn.edu.ar", now));
        step(taken, i -> i.decide(RoomRequestStatus.IN_EVALUATION, "a@frc.utn.edu.ar", null, now));
        step(taken, i -> i.takeOverFromBuilding("lo resuelvo yo"));
        jdbc.update("INSERT INTO solicitud_item_asignacion (id_item, id_ocurrencia, id_aula, orden) VALUES (?, ?, ?, 1)",
                taken, unallocated(MONDAY, bandStart(), 60, 10).occurrenceId(), room(building, 20).getId());

        JsonNode root = getJson(mockMvc, REQUESTS, "buildingId", id(building));

        assertThat(root.get("received").asInt()).isEqualTo(3);
        assertThat(root.at("/answers/total").asInt()).isEqualTo(3);
        assertThat(root.at("/answers/acceptedByDeadline").asInt()).isEqualTo(1);
        assertThat(root.at("/answers/confirmed").asInt()).isEqualTo(1);
        assertThat(root.at("/answers/reopened").asInt()).isEqualTo(1);
        assertThat(root.at("/routing/derived").asInt()).isEqualTo(3);
        assertThat(root.at("/routing/returned").asInt()).isEqualTo(1);
        assertThat(root.at("/routing/takenOver").asInt()).isEqualTo(1);
    }
}
