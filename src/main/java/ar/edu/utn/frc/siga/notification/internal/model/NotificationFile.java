package ar.edu.utn.frc.siga.notification.internal.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "notificacion_adjunto")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class NotificationFile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_notificacion_adjunto")
    private Long id;

    @Column(name = "id_notificacion", nullable = false)
    private Long notificationId;

    @Column(name = "nombre", nullable = false)
    private String name;

    @Column(name = "tipo", nullable = false, length = 150)
    private String contentType;

    @Column(name = "tamano", nullable = false)
    private long size;

    @Column(name = "contenido", nullable = false)
    private byte[] content;

    public NotificationFile(Long notificationId, String name, String contentType, byte[] content) {
        this.notificationId = notificationId;
        this.name = name;
        this.contentType = contentType;
        this.size = content.length;
        this.content = content;
    }
}
