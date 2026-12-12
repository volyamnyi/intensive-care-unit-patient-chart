package com.superhumans.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.superhumans.entity.core.PermissionCodes;
import com.superhumans.entity.core.User;
import com.superhumans.entity.core.UserRole;
import com.superhumans.mapper.UserMapper;
import com.superhumans.service.PermissionService;
import com.superhumans.service.UserService;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

@ExtendWith(MockitoExtension.class)
class UserControllerTest {

    @Mock
    private UserService userService;
    @Mock
    private UserMapper userMapper;
    @Mock
    private PermissionService permissionService;

    @InjectMocks
    private UserController controller;

    @Test
    void getMyPermissions_passesRoleAndActualUserId() {
        User user = User.builder()
                .id(7L)
                .login("doctor")
                .fullName("Лікар")
                .role(UserRole.DOCTOR)
                .build();
        when(userService.findByLogin("doctor")).thenReturn(Optional.of(user));
        when(permissionService.permissionsForUser(UserRole.DOCTOR, 7L))
                .thenReturn(Set.of(PermissionCodes.EQUIPMENT_CHECK));

        var auth = new UsernamePasswordAuthenticationToken("doctor", 1L, List.of());
        var response = controller.getMyPermissions(auth);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsExactly(PermissionCodes.EQUIPMENT_CHECK);
        verify(permissionService).permissionsForUser(UserRole.DOCTOR, 7L);
    }

    @Test
    void getMyPermissions_unknownUserIsNotFound() {
        when(userService.findByLogin("missing")).thenReturn(Optional.empty());

        var auth = new UsernamePasswordAuthenticationToken("missing", 1L, List.of());
        var response = controller.getMyPermissions(auth);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}