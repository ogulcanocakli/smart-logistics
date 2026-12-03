package com.smartlogistics.identity.infrastructure.persistence;

import com.smartlogistics.identity.domain.model.RoleInfo;
import com.smartlogistics.identity.domain.repository.RoleRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Repository
class JdbcRoleRepository implements RoleRepository {

    private final JdbcClient jdbc;

    JdbcRoleRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<RoleInfo> findAll() {
        Map<String, String> descriptions = new LinkedHashMap<>();
        jdbc.sql("SELECT name, description FROM roles ORDER BY name")
                .query((rs, i) -> Map.entry(rs.getString("name"), rs.getString("description"))).list()
                .forEach(e -> descriptions.put(e.getKey(), e.getValue()));
        Map<String, Set<String>> permissions = new LinkedHashMap<>();
        jdbc.sql("SELECT role_name, permission_name FROM role_permissions ORDER BY role_name, permission_name")
                .query((rs, i) -> Map.entry(rs.getString("role_name"), rs.getString("permission_name"))).list()
                .forEach(e -> permissions.computeIfAbsent(e.getKey(), k -> new java.util.TreeSet<>()).add(e.getValue()));
        return descriptions.entrySet().stream()
                .map(e -> new RoleInfo(e.getKey(), e.getValue(), permissions.getOrDefault(e.getKey(), Set.of())))
                .toList();
    }

    @Override
    public Set<String> existing(Set<String> names) {
        if (names.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(jdbc.sql("SELECT name FROM roles WHERE name IN (:names)").param("names", names)
                .query(String.class).list());
    }

    @Override
    public Set<String> permissionsOf(Set<String> roleNames) {
        if (roleNames.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(jdbc.sql("SELECT DISTINCT permission_name FROM role_permissions WHERE role_name IN (:r)")
                .param("r", roleNames).query(String.class).list());
    }
}
