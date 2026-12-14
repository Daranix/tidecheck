package io.tidecheck.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.quarkus.runtime.annotations.RegisterForReflection;
import java.util.Map;

/** Shared JSON body for REST validation and operation errors. */
@RegisterForReflection
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorResponse(
        String error,
        Map<String, String> fields) {

    public static ErrorResponse of(String error) {
        return new ErrorResponse(error, null);
    }
}
