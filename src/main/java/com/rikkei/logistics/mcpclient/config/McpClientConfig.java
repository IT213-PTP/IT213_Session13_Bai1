package com.rikkei.logistics.mcpclient.config;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.ServerParameters;
import io.modelcontextprotocol.client.transport.StdioClientTransport;
import io.modelcontextprotocol.spec.McpSchema.Implementation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import jakarta.annotation.PreDestroy;
import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@Configuration
public class McpClientConfig {

    private static final Logger log = LoggerFactory.getLogger(McpClientConfig.class);
    
    // Track transports for graceful shutdown of Windows sub-processes
    private final List<StdioClientTransport> activeTransports = new ArrayList<>();

    /**
     * Postgres MCP Server Client Bean
     * Connects to Postgres MCP Server via npx @modelcontextprotocol/server-postgres
     */
    @Bean(name = "postgresMcpClient")
    public McpSyncClient postgresMcpClient() {
        log.info("[McpConfig] Initializing Postgres MCP Client via Stdio Transport...");

        // Windows CMD execution for NPX
        String dbUrl = "postgresql://postgres:postgres@localhost:5432/rikkei_logistics_db";
        
        ServerParameters serverParams = ServerParameters.builder("cmd.exe")
                .args("/c", "npx", "-y", "@modelcontextprotocol/server-postgres", dbUrl)
                .build();

        StdioClientTransport transport = new StdioClientTransport(serverParams);
        activeTransports.add(transport);

        McpSyncClient client = McpClient.sync(transport)
                .requestTimeout(Duration.ofSeconds(15))
                .clientInfo(new Implementation("RikkeiExpress-PostgresClient", "1.0.0"))
                .build();

        client.initialize();
        log.info("[McpConfig] Postgres MCP Client initialized successfully.");
        return client;
    }

    /**
     * FileSystem MCP Server Client Bean
     * Connects to FileSystem MCP Server via npx @modelcontextprotocol/server-filesystem
     */
    @Bean(name = "filesystemMcpClient")
    public McpSyncClient filesystemMcpClient() {
        log.info("[McpConfig] Initializing FileSystem MCP Client via Stdio Transport...");

        // Standardize Windows Path to prevent backslash escaping issues (e.g. C:\data\logistics)
        String rawPath = "C:/data/logistics/";
        Path normalizedPath = Paths.get(rawPath).toAbsolutePath().normalize();
        String safePathString = normalizedPath.toString().replace('\\', '/');

        // Ensure target directory exists on Windows
        File dir = normalizedPath.toFile();
        if (!dir.exists()) {
            dir.mkdirs();
        }

        log.info("[McpConfig] Safe Normalized Path for Windows: {}", safePathString);

        ServerParameters serverParams = ServerParameters.builder("cmd.exe")
                .args("/c", "npx", "-y", "@modelcontextprotocol/server-filesystem", safePathString)
                .build();

        StdioClientTransport transport = new StdioClientTransport(serverParams);
        activeTransports.add(transport);

        McpSyncClient client = McpClient.sync(transport)
                .requestTimeout(Duration.ofSeconds(15))
                .clientInfo(new Implementation("RikkeiExpress-FileSystemClient", "1.0.0"))
                .build();

        client.initialize();
        log.info("[McpConfig] FileSystem MCP Client initialized successfully.");
        return client;
    }

    /**
     * Graceful Shutdown Hook to prevent Orphaned Subprocesses (cmd.exe / node.exe) on Windows
     */
    @PreDestroy
    public void cleanupOrphanedProcesses() {
        log.info("[McpConfig] Initiating Graceful Shutdown: Terminating MCP Server sub-processes...");
        for (StdioClientTransport transport : activeTransports) {
            try {
                transport.close();
            } catch (Exception e) {
                log.error("[McpConfig] Error closing transport during shutdown: {}", e.getMessage());
            }
        }
        log.info("[McpConfig] All MCP Server sub-processes closed cleanly.");
    }
}
