package io.tidecheck.api;

import io.tidecheck.feature.auth.domain.AccessDeniedException;
import jakarta.persistence.PersistenceException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.jboss.logging.Logger;
import org.jboss.resteasy.reactive.RestResponse;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;

/** Maps domain, validation, persistence, and upstream failures to structured JSON responses. */
public class ApiExceptionMapper {

    private static final Logger LOG = Logger.getLogger(ApiExceptionMapper.class);

    @ServerExceptionMapper
    public RestResponse<Map<String, Object>> mapFieldValidation(FieldValidationException exception) {
        String message = exception.getMessage() == null || exception.getMessage().isBlank()
                ? "validation failed"
                : exception.getMessage();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", message);
        body.put("fields", exception.fields());
        return RestResponse.ResponseBuilder
                .<Map<String, Object>>create(Response.Status.BAD_REQUEST, body)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .build();
    }

    @ServerExceptionMapper
    public RestResponse<Map<String, Object>> mapAccessDenied(AccessDeniedException exception) {
        return RestResponse.ResponseBuilder
                .<Map<String, Object>>create(
                        Response.Status.FORBIDDEN,
                        Map.of("error", exception.getMessage() == null ? "forbidden" : exception.getMessage()))
                .type(MediaType.APPLICATION_JSON_TYPE)
                .build();
    }

    @ServerExceptionMapper
    public RestResponse<Map<String, Object>> mapIllegalArgument(IllegalArgumentException exception) {
        String message = exception.getMessage() == null || exception.getMessage().isBlank()
                ? "invalid request"
                : exception.getMessage();
        return RestResponse.ResponseBuilder
                .<Map<String, Object>>create(Response.Status.BAD_REQUEST, Map.of("error", message))
                .type(MediaType.APPLICATION_JSON_TYPE)
                .build();
    }

    @ServerExceptionMapper
    public RestResponse<Map<String, Object>> mapConstraintViolation(ConstraintViolationException exception) {
        Map<String, String> fields = new LinkedHashMap<>();
        for (ConstraintViolation<?> violation : exception.getConstraintViolations()) {
            String path = violation.getPropertyPath().toString();
            int dot = path.lastIndexOf('.');
            String field = dot >= 0 ? path.substring(dot + 1) : path;
            fields.putIfAbsent(field, violation.getMessage());
        }
        String summary = exception.getConstraintViolations().stream()
                .map(ConstraintViolation::getMessage)
                .distinct()
                .collect(Collectors.joining("; "));
        if (summary.isBlank()) {
            summary = "validation failed";
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", summary);
        body.put("fields", fields);
        return RestResponse.ResponseBuilder
                .<Map<String, Object>>create(Response.Status.BAD_REQUEST, body)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .build();
    }

    @ServerExceptionMapper
    public RestResponse<Map<String, Object>> mapIllegalState(IllegalStateException exception) {
        String message = exception.getMessage() == null || exception.getMessage().isBlank()
                ? "upstream operation failed"
                : exception.getMessage();
        LOG.warnf("Upstream or state failure: %s", message);
        return RestResponse.ResponseBuilder
                .<Map<String, Object>>create(Response.Status.BAD_GATEWAY, Map.of("error", message))
                .type(MediaType.APPLICATION_JSON_TYPE)
                .build();
    }

    @ServerExceptionMapper
    public RestResponse<Map<String, Object>> mapPersistence(PersistenceException exception) {
        String sqlState = findSqlState(exception);
        if ("23505".equals(sqlState)) {
            return RestResponse.ResponseBuilder
                    .<Map<String, Object>>create(Response.Status.CONFLICT, Map.of("error", "Resource already exists"))
                    .type(MediaType.APPLICATION_JSON_TYPE)
                    .build();
        }
        if ("23503".equals(sqlState)) {
            return RestResponse.ResponseBuilder
                    .<Map<String, Object>>create(
                            Response.Status.BAD_REQUEST,
                            Map.of("error", "Referenced resource does not exist"))
                    .type(MediaType.APPLICATION_JSON_TYPE)
                    .build();
        }
        LOG.error("Unhandled persistence exception", exception);
        return RestResponse.ResponseBuilder
                .<Map<String, Object>>create(
                        Response.Status.INTERNAL_SERVER_ERROR,
                        Map.of("error", "Database operation failed"))
                .type(MediaType.APPLICATION_JSON_TYPE)
                .build();
    }

    private static String findSqlState(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof SQLException sqlException && sqlException.getSQLState() != null) {
                return sqlException.getSQLState();
            }
            current = current.getCause();
        }
        return null;
    }
}
