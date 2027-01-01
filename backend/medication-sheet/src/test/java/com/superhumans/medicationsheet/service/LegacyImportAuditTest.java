package com.superhumans.medicationsheet.service;

import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.AuditEventFactory;
import com.superhumans.audit.AuditEventSerializer;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LegacyImportAuditTest {
    @Test void eventsUseTheImportConnectionAndTrustedActor() throws Exception {
        var serializer = new AuditEventSerializer(JsonMapper.builder().build());
        var service = new LegacyImportService(null, new AuditEventFactory(), serializer);
        var connection = mock(Connection.class);
        var insert = mock(PreparedStatement.class);
        when(connection.prepareStatement(contains("llp.audit_outbox"))).thenReturn(insert);
        when(insert.executeUpdate()).thenReturn(1);
        String id = UUID.randomUUID().toString();
        var audit = service.audit(connection);
        try {
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                    "admin",42L,List.of(new SimpleGrantedAuthority("ROLE_ADMINISTRATOR"))));
            audit.previewed(3);
            audit.created(7,id);
            audit.updated(7,id);
        } finally {
            SecurityContextHolder.clearContext();
        }
        var payload = ArgumentCaptor.forClass(String.class);
        var hash = ArgumentCaptor.forClass(String.class);
        verify(insert,times(3)).executeUpdate();
        verify(insert,times(3)).setString(eq(2),payload.capture());
        verify(insert,times(3)).setString(eq(3),hash.capture());
        var events = payload.getAllValues().stream().map(serializer::deserialize).toList();
        assertEquals("medication.list.view",events.get(0).action());
        assertEquals(3,events.get(0).affectedRecords());
        assertNull(events.get(0).target());
        assertEquals("medication.list.create",events.get(1).action());
        assertEquals("medication.list.reimport",events.get(2).action());
        assertEquals(id,events.get(2).target().entityId());
        assertEquals(id,events.get(1).target().entityId());
        assertEquals(AuditEvent.AuditSource.ADMIN_TOOL,events.get(1).source());
        assertEquals(events.stream().map(serializer::sha256).toList(),hash.getAllValues());
        verify(connection,never()).commit();
    }
}
