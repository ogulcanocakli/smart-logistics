package com.smartlogistics.search.application.query;

import java.util.List;

public record SearchPage<T>(List<T> content, int page, int size, long totalElements, int totalPages) {
}
