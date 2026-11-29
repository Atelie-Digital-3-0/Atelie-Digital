package br.com.ateliedigital.audit.model;

import org.hibernate.envers.RevisionListener;

public class AuditRevisionListener implements RevisionListener {

    @Override
    public void newRevision(Object revisionEntity) {
        ((AuditRevision) revisionEntity).setActorId(CurrentActor.id());
    }
}
