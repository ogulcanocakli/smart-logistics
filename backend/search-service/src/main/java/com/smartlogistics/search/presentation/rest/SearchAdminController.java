package com.smartlogistics.search.presentation.rest;

import com.smartlogistics.search.application.projection.RebuildService;
import com.smartlogistics.search.infrastructure.elasticsearch.IndexEntity;
import com.smartlogistics.search.infrastructure.elasticsearch.IndexManager;
import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.RequiresPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/search/admin")
@Tag(name = "Search administration")
public class SearchAdminController {

    private final RebuildService rebuild;
    private final IndexManager indexManager;

    public SearchAdminController(RebuildService rebuild, IndexManager indexManager) {
        this.rebuild = rebuild;
        this.indexManager = indexManager;
    }

    @PostMapping("/rebuild")
    @RequiresPermission(Permissions.SEARCH_ADMIN)
    @Operation(summary = "Tum indeksleri Kafka olaylarindan yeniden olustur",
            description = "202 Accepted: arka planda calisir; alias'lar bitince atomik olarak yeni indekslere tasinir (arama kesintisiz). "
                    + "Zaten calisiyorsa 409. Ilerleme: GET /rebuild.")
    public ResponseEntity<RebuildService.Status> rebuild() {
        return ResponseEntity.accepted().body(rebuild.start());
    }

    @GetMapping("/rebuild")
    @RequiresPermission(Permissions.SEARCH_ADMIN)
    @Operation(summary = "Son yeniden olusturma durumu")
    public RebuildService.Status rebuildStatus() {
        return rebuild.status();
    }

    @GetMapping("/indices")
    @RequiresPermission(Permissions.SEARCH_ADMIN)
    @Operation(summary = "Alias -> fiziksel indeks ve dokuman sayilari")
    public Map<String, IndexManager.IndexInfo> indices() {
        Map<String, IndexManager.IndexInfo> result = new LinkedHashMap<>();
        indexManager.describe().forEach((entity, info) -> result.put(entity.alias(), info));
        return result;
    }
}
