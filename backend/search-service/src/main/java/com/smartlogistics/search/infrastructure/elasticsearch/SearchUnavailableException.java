package com.smartlogistics.search.infrastructure.elasticsearch;

/** Elasticsearch erisilemiyor veya hata dondu. Arama tamamlayici bir yetenektir: API 503 ile yanit verir. */
public class SearchUnavailableException extends RuntimeException {

    private final int status;

    public SearchUnavailableException(String message, Throwable cause) {
        super(message, cause);
        this.status = 0;
    }

    public SearchUnavailableException(int status, String message) {
        super(message);
        this.status = status;
    }

    /** Elasticsearch'un HTTP durumu; baglanti hatasinda 0. */
    public int status() {
        return status;
    }
}
