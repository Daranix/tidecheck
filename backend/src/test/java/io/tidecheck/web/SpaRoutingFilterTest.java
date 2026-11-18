package io.tidecheck.web;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SpaRoutingFilterTest {

    @Test
    void allowsSpaHistoryRoutes() {
        assertTrue(SpaRoutingFilter.shouldFallbackToSpa("/images"));
        assertTrue(SpaRoutingFilter.shouldFallbackToSpa("/vulnerabilities"));
        assertTrue(SpaRoutingFilter.shouldFallbackToSpa("/repositories"));
        assertTrue(SpaRoutingFilter.shouldFallbackToSpa("/scheduled-scans"));
        assertTrue(SpaRoutingFilter.shouldFallbackToSpa("/login"));
    }

    @Test
    void skipsApiHealthStaticAssetsAndRoot() {
        assertFalse(SpaRoutingFilter.shouldFallbackToSpa("/"));
        assertFalse(SpaRoutingFilter.shouldFallbackToSpa("/index.html"));
        assertFalse(SpaRoutingFilter.shouldFallbackToSpa("/api"));
        assertFalse(SpaRoutingFilter.shouldFallbackToSpa("/api/dashboard"));
        assertFalse(SpaRoutingFilter.shouldFallbackToSpa("/q"));
        assertFalse(SpaRoutingFilter.shouldFallbackToSpa("/q/health/ready"));
        assertFalse(SpaRoutingFilter.shouldFallbackToSpa("/assets/app-123.js"));
        assertFalse(SpaRoutingFilter.shouldFallbackToSpa("/favicon.svg"));
    }
}
