--liquibase formatted sql

--changeset shift-handover:3
--comment Explicit department membership/authority; role alone never supplies clinical scope.
CREATE TABLE handover_department_members (
    department_id UUID NOT NULL,
    user_id BIGINT NOT NULL CHECK (user_id > 0),
    manages_assignments BOOLEAN NOT NULL DEFAULT FALSE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (department_id, user_id)
);
--rollback DROP TABLE handover_department_members;

--changeset shift-handover:4
--comment Aggregate lock and optimistic version; one handover per department and incoming shift date.
CREATE TABLE handovers (
    id UUID PRIMARY KEY,
    department_id UUID NOT NULL,
    incoming_date DATE NOT NULL,
    outgoing_doctor_id BIGINT NOT NULL CHECK (outgoing_doctor_id > 0),
    incoming_doctor_id BIGINT NOT NULL CHECK (incoming_doctor_id > 0),
    revision INTEGER NOT NULL CHECK (revision > 0),
    version INTEGER NOT NULL DEFAULT 0 CHECK (version >= 0),
    status VARCHAR(32) NOT NULL CHECK (status IN
        ('DRAFT', 'READY_TO_SUBMIT', 'AWAITING_ACCEPTANCE', 'RETURNED', 'COMPLETED')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    accepted_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT handover_distinct_assigned_doctors CHECK (outgoing_doctor_id <> incoming_doctor_id),
    CONSTRAINT handover_shift_unique UNIQUE (department_id, incoming_date),
    CONSTRAINT handover_accept_time CHECK
        ((status = 'COMPLETED' AND accepted_at IS NOT NULL) OR (status <> 'COMPLETED' AND accepted_at IS NULL))
);
--rollback DROP TABLE handovers;

--changeset shift-handover:5
--comment Revision content is updated only before freeze; prior revisions are never overwritten by return.
CREATE TABLE handover_revisions (
    handover_id UUID NOT NULL REFERENCES handovers(id),
    revision INTEGER NOT NULL CHECK (revision > 0),
    summary VARCHAR(20000) NOT NULL DEFAULT '',
    no_issues BOOLEAN NOT NULL DEFAULT FALSE,
    frozen_at TIMESTAMP WITH TIME ZONE,
    PRIMARY KEY (handover_id, revision)
);
--rollback DROP TABLE handover_revisions;

--changeset shift-handover:6
--comment Separate side confirmations with real actor identity, including explicit administrative exception.
CREATE TABLE handover_confirmations (
    id UUID PRIMARY KEY,
    handover_id UUID NOT NULL,
    revision INTEGER NOT NULL,
    side VARCHAR(16) NOT NULL CHECK (side IN ('OUTGOING', 'INCOMING')),
    actor_id BIGINT NOT NULL CHECK (actor_id > 0),
    actor_role VARCHAR(32) NOT NULL,
    replaced_doctor_id BIGINT NOT NULL CHECK (replaced_doctor_id > 0),
    administrative BOOLEAN NOT NULL,
    reason VARCHAR(500),
    confirmed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    FOREIGN KEY (handover_id, revision) REFERENCES handover_revisions(handover_id, revision),
    CONSTRAINT handover_confirmation_side UNIQUE (handover_id, revision, side),
    CONSTRAINT handover_confirmation_identity CHECK
        ((administrative = TRUE AND actor_role IN ('ADMINISTRATOR', 'HEAD_OF_DEPARTMENT')
            AND reason IS NOT NULL AND LENGTH(TRIM(reason)) > 0)
         OR (administrative = FALSE AND actor_id = replaced_doctor_id
            AND actor_role IN ('DOCTOR', 'HEAD_OF_DEPARTMENT')))
);
--rollback DROP TABLE handover_confirmations;

--changeset shift-handover:7
--comment Atomic command replay result, mandatory local audit and notification queue.
CREATE TABLE handover_commands (
    handover_id UUID NOT NULL REFERENCES handovers(id),
    actor_id BIGINT NOT NULL,
    request_key UUID NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,
    result_version INTEGER NOT NULL,
    result_revision INTEGER NOT NULL,
    result_status VARCHAR(32) NOT NULL,
    PRIMARY KEY (handover_id, actor_id, request_key)
);
CREATE TABLE handover_events (
    id UUID PRIMARY KEY,
    handover_id UUID NOT NULL REFERENCES handovers(id),
    revision INTEGER NOT NULL,
    actor_id BIGINT NOT NULL,
    actor_role VARCHAR(32) NOT NULL,
    action VARCHAR(32) NOT NULL,
    reason VARCHAR(500),
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE TABLE handover_notifications (
    event_id UUID PRIMARY KEY REFERENCES handover_events(id),
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'DELIVERED', 'FAILED'))
);
--rollback DROP TABLE handover_notifications;
--rollback DROP TABLE handover_events;
--rollback DROP TABLE handover_commands;
