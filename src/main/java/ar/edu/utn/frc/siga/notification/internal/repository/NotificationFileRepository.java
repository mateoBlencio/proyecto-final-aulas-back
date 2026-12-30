package ar.edu.utn.frc.siga.notification.internal.repository;

import ar.edu.utn.frc.siga.notification.internal.model.NotificationFile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Set;

public interface NotificationFileRepository extends JpaRepository<NotificationFile, Long> {

    List<NotificationFile> findByNotificationIdOrderById(Long notificationId);

    List<NotificationFileRow> findByNotificationIdInOrderById(Collection<Long> notificationIds);

    @Query("SELECT DISTINCT f.notificationId FROM NotificationFile f WHERE f.notificationId IN :ids")
    Set<Long> findNotificationsWithFiles(@Param("ids") Collection<Long> ids);
}
