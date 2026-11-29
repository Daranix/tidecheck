package io.tidecheck.api;

import jakarta.ws.rs.QueryParam;

public class PageQueryParams {

    @QueryParam("sortBy")
    private String sortBy;

    @QueryParam("sortDir")
    private String sortDir;

    @QueryParam("page")
    private Integer page;

    @QueryParam("size")
    private Integer size;

    public String sortBy() {
        return sortBy;
    }

    public String sortDir() {
        return sortDir;
    }

    public Integer page() {
        return page;
    }

    public Integer size() {
        return size;
    }
}
