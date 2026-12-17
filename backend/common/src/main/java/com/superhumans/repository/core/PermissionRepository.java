package com.superhumans.repository.core;

import com.superhumans.entity.core.Permission;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository of the permission catalog. */
public interface PermissionRepository extends JpaRepository<Permission, String> {

    /**
     * Personal equipment level of an active (not soft-deleted) user. The query
     * is only issued when the feature is ON and an equipment code is checked,
     * so an OFF deployment at core 022 never touches the new column.
     */
    @Query(value = """
            SELECT equipment_access
            FROM users
            WHERE id = :userId AND is_deleted IS NOT TRUE
            """, nativeQuery = true)
    Optional<String> equipmentAccess(@Param("userId") long userId);
}
