package com.rikkei.logistics.mcpclient.runner;

import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpSchema.ListToolsResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

@Component
public class McpClientRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(McpClientRunner.class);

    private final McpSyncClient postgresMcpClient;
    private final McpSyncClient filesystemMcpClient;

    public McpClientRunner(
            @Qualifier("postgresMcpClient") McpSyncClient postgresMcpClient,
            @Qualifier("filesystemMcpClient") McpSyncClient filesystemMcpClient) {
        this.postgresMcpClient = postgresMcpClient;
        this.filesystemMcpClient = filesystemMcpClient;
    }

    @Override
    public void run(String... args) throws Exception {
        log.info("==================================================================");
        log.info(">>> VERIFYING MULTI-SERVER MCP CLIENT CONNECTIVITY (WINDOWS) <<<");
        log.info("==================================================================");

        // 1. Check Postgres MCP Client
        try {
            log.info("[TEST 1] Querying Tools from Postgres MCP Server (rikkei_logistics_db)...");
            ListToolsResult pgTools = postgresMcpClient.listTools();
            log.info("[TEST 1 SUCCESS] Postgres MCP Server returned {} tools.", pgTools.tools().size());
            pgTools.tools().forEach(tool -> log.info("   - Tool: {} | Description: {}", tool.name(), tool.description()));
        } catch (Exception e) {
            log.warn("[TEST 1 NOTE] Postgres MCP Server initialization check: {}", e.getMessage());
        }

        // 2. Check FileSystem MCP Client
        try {
            log.info("[TEST 2] Querying Tools from FileSystem MCP Server (C:/data/logistics/)...");
            ListToolsResult fsTools = filesystemMcpClient.listTools();
            log.info("[TEST 2 SUCCESS] FileSystem MCP Server returned {} tools.", fsTools.tools().size());
            fsTools.tools().forEach(tool -> log.info("   - Tool: {} | Description: {}", tool.name(), tool.description()));
        } catch (Exception e) {
            log.error("[TEST 2 ERROR] FileSystem MCP Server error: {}", e.getMessage());
        }

        log.info("==================================================================");
        log.info(">>> MCP CLIENT MULTI-SERVER CONNECTIVITY TEST COMPLETED <<<");
        log.info("==================================================================");
    }
}
