package ar.edu.utn.frc.siga.mailbox.internal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

interface CannedReplyRepository extends JpaRepository<CannedReply, Long> {

    List<CannedReply> findAllByOrderByNameAsc();

    Optional<CannedReply> findByNameIgnoreCase(String name);
}
