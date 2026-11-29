package br.com.ateliedigital.audit.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.envers.RevisionEntity;
import org.hibernate.envers.RevisionNumber;
import org.hibernate.envers.RevisionTimestamp;

/** Revisão do Envers: quando a alteração aconteceu e quem a fez. */
@Entity
@Table(name = "revinfo", schema = "audit")
@RevisionEntity(AuditRevisionListener.class)
@Getter
@Setter
public class AuditRevision {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @RevisionNumber
    @Column(name = "rev")
    private long id;

    @RevisionTimestamp
    @Column(name = "revtstmp", nullable = false)
    private long timestamp;

    @Column(name = "actor_id", nullable = false, length = 50)
    private String actorId;
}
