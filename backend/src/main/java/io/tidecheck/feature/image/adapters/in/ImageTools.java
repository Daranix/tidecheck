package io.tidecheck.feature.image.adapters.in;

import io.quarkiverse.mcp.server.McpConnection;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.tidecheck.feature.image.application.ImageService;
import io.tidecheck.feature.image.application.ImageService.ImageView;
import io.tidecheck.feature.image.application.ImageService.RegisterImage;
import io.tidecheck.feature.mcp.application.AbstractMcpTools;
import io.tidecheck.feature.auth.domain.ApiScope;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Image inventory and registration tools. */
@ApplicationScoped
public class ImageTools extends AbstractMcpTools {

    @Inject
    ImageService imageService;

    @Tool(name = "list_images", description = "List all active tracked container images in Tidecheck.")
    ToolResponse listImages(McpConnection connection) {
        return execute(connection, ApiScope.MCP_READ, () -> {
            List<ImageView> images = QuarkusTransaction.requiringNew().call(imageService::list);
            return Map.of("images", images);
        });
    }

    @Tool(name = "register_image", description = "Register a container image reference in Tidecheck before scanning or scheduling.")
    ToolResponse registerImage(
            @ToolArg(required = false, description = "Container image reference (e.g. nginx:latest or ghcr.io/org/app:1.0)") String reference,
            @ToolArg(required = false, description = "CPU architecture", defaultValue = "amd64") String architecture,
            McpConnection connection) {
        return execute(connection, ApiScope.MCP_SCAN, () -> {
            ImageView view = imageService.register(new RegisterImage(reference, architecture));
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("image", view);
            result.put("id", view.id());
            result.put("reference", view.reference());
            result.put("architecture", view.architecture());
            result.put("sourceType", view.sourceType());
            result.put("status", view.status());
            return result;
        });
    }
}
