package ar.edu.utn.frc.siga.space.specification;

import ar.edu.utn.frc.siga.space.exception.SpaceDomainException;
import ar.edu.utn.frc.siga.space.model.Classroom;
import ar.edu.utn.frc.siga.space.model.ClassroomResource;
import ar.edu.utn.frc.siga.space.model.ResourceValueKind;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.query.QueryUtils;

public final class ClassroomListSort {

    private static final Map<String, String> ALLOWED = Map.of(
            "id", "id",
            "roomNumber", "roomNumber",
            "capacity", "capacity",
            "building", "building.name",
            "classroomType", "classroomType.description",
            "permissionMode", "permissionMode",
            "observations", "observations",
            "enabled", "deletedAt");

    private static final String TIEBREAKER_PROPERTY = "id";
    private static final String RESOURCES = "resources";

    private ClassroomListSort() {
    }

    public static Pageable apply(Pageable pageable) {
        List<Sort.Order> orders = new ArrayList<>();
        pageable.getSort().forEach(order -> orders.add(translate(order)));

        boolean hasTiebreaker = orders.stream().anyMatch(order -> order.getProperty().equals(TIEBREAKER_PROPERTY));
        if (!hasTiebreaker) {
            orders.add(Sort.Order.asc(TIEBREAKER_PROPERTY));
        }

        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by(orders));
    }

    /** The amount of equipment is a sum over another table, which a {@link Pageable} cannot express. */
    public static boolean needsSpecification(Sort sort) {
        return sort.getOrderFor(RESOURCES) != null;
    }

    /** The same order as {@link #apply}, for a query whose pageable carries no sort. */
    public static Specification<Classroom> toSpecification(Sort sort) {
        return (root, query, cb) -> {
            if (!Long.class.equals(query.getResultType())) {
                List<Order> orders = new ArrayList<>();
                for (Sort.Order order : sort) {
                    if (order.getProperty().equals(RESOURCES)) {
                        Expression<Long> amount = resourceAmount(root, query, cb);
                        orders.add(order.isAscending() ? cb.asc(amount) : cb.desc(amount));
                    } else {
                        orders.addAll(QueryUtils.toOrders(Sort.by(translate(order)), root, cb));
                    }
                }
                orders.add(cb.asc(root.get(TIEBREAKER_PROPERTY)));
                query.orderBy(orders);
            }
            return cb.conjunction();
        };
    }

    private static Expression<Long> resourceAmount(Root<Classroom> root, CriteriaQuery<?> query, CriteriaBuilder cb) {
        Subquery<Long> total = query.subquery(Long.class);
        Root<ClassroomResource> resource = total.from(ClassroomResource.class);
        Expression<Integer> quantity = resource.get("quantity");
        Expression<Integer> counted = cb.<Integer>selectCase()
                .when(cb.and(cb.equal(resource.get("resourceType").get("valueKind"), ResourceValueKind.BOOLEAN),
                        cb.greaterThan(quantity, 1)), 1)
                .otherwise(quantity);
        total.select(cb.sumAsLong(counted))
                .where(cb.equal(resource.get("classroom"), root), cb.isNull(resource.get("deletedAt")),
                        cb.isNull(resource.get("resourceType").get("deletedAt")));
        return cb.coalesce(total, 0L);
    }

    private static Sort.Order translate(Sort.Order order) {
        String jpaProperty = ALLOWED.get(order.getProperty());
        if (jpaProperty == null) {
            throw new SpaceDomainException(
                    "Campo de ordenamiento inválido: '" + order.getProperty() + "'. Válidos: "
                            + Stream.concat(ALLOWED.keySet().stream(), Stream.of(RESOURCES)).sorted().toList());
        }
        return order.isAscending() ? Sort.Order.asc(jpaProperty) : Sort.Order.desc(jpaProperty);
    }
}
