package io.tidecheck.web;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SpaFallbackFilterTest {

    @Test
    void allowsSpaHistoryRoutes() {
        assertTrue(SpaFallbackFilter.shouldFallbackToSpa("/images"));
        assertTrue(SpaFallbackFilter.shouldFallbackToSpa("/vulnerabilities"));
        assertTrue(SpaFallbackFilter.shouldFallbackToSpa("/registries"));
        assertTrue(SpaFallbackFilter.shouldFallbackToSpa("/scheduled-scans"));
        assertTrue(SpaFallbackFilter.shouldFallbackToSpa("/api-docs"));
        assertTrue(SpaFallbackFilter.shouldFallbackToSpa("/login"));
    }

    @Test
    void skipsApiHealthStaticAssetsAndRoot() {
        assertFalse(SpaFallbackFilter.shouldFallbackToSpa("/"));
        assertFalse(SpaFallbackFilter.shouldFallbackToSpa("/index.html"));
        assertFalse(SpaFallbackFilter.shouldFallbackToSpa("/api"));
        assertFalse(SpaFallbackFilter.shouldFallbackToSpa("/api/dashboard"));
        assertFalse(SpaFallbackFilter.shouldFallbackToSpa("/api/mcp"));
        assertFalse(SpaFallbackFilter.shouldFallbackToSpa("/q"));
        assertFalse(SpaFallbackFilter.shouldFallbackToSpa("/q/health/ready"));
        assertFalse(SpaFallbackFilter.shouldFallbackToSpa("/q/openapi"));
        assertFalse(SpaFallbackFilter.shouldFallbackToSpa("/q/swagger-ui/"));
        assertFalse(SpaFallbackFilter.shouldFallbackToSpa("/assets/app-123.js"));
        assertFalse(SpaFallbackFilter.shouldFallbackToSpa("/favicon.svg"));
    }
}
