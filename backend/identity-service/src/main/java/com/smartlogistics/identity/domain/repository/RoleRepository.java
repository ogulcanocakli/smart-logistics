package com.smartlogistics.identity.domain.repository;

import com.smartlogistics.identity.domain.model.RoleInfo;

import java.util.List;
import java.util.Set;

public interface RoleRepository {

    List<RoleInfo> findAll();

    /** Verilen rol adlarindan veritabaninda bulunanlar. */
    Set<String> existing(Set<String> names);

    /** Verilen rollerin izinlerinin birlesimi. */
    Set<String> permissionsOf(Set<String> roleNames);
}
