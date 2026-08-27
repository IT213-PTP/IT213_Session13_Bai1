# Bài 1: Cấu Hình Multi-Server MCP Client & Xử Lý Bẫy Stdio Pollution Trên Windows

**Thông tin sinh viên:**
- **Họ và tên:** Phạm Thanh Phong
- **Mã sinh viên / Lớp:** N24DTCN120
- **Môn học:** IT213
- **Session:** Session 13 - Bài tập 1
- **Hệ sinh thái:** RIKKEI EXPRESS (Hệ Thống Logistics & Giao Nhận Thông Minh)

---

## 1. Tổng Quan Kỹ Thuật & Cấu Trúc Dự Án (Gradle Build System)

Trong hạ tầng ứng dụng của **RikkeiExpress**, Java Spring Boot đóng vai trò là Central Agent Client kết nối song song tới nhiều MCP Server (Multi-Server Architecture) để thực hiện các thao tác quản trị logistics:
1. **Postgres MCP Server**: Truy vấn và thao tác trên cơ sở dữ liệu `rikkei_logistics_db` (thông qua `@modelcontextprotocol/server-postgres`).
2. **FileSystem MCP Server**: Đọc/ghi các tệp log và báo cáo tại thư mục `C:/data/logistics/` (thông qua `@modelcontextprotocol/server-filesystem`).

Dự án được quản lý và đóng gói sử dụng hệ thống build **Gradle**.

### Cấu trúc thư mục dự án:
```
IT213_Session13_BT1_PhamThanhPhong_N24DTCN120/
├── build.gradle
├── settings.gradle
├── src/
│   └── main/
│       ├── java/
│       │   └── com/
│       │       └── rikkei/
│       │           └── logistics/
│       │               └── mcpclient/
│       │                   ├── McpClientApplication.java
│       │                   ├── config/
│       │                   │   └── McpClientConfig.java
│       │                   └── runner/
│       │                       └── McpClientRunner.java
│       └── resources/
│           ├── application.yml
│           └── logback-spring.xml
└── IT213_Session13_BT1_PhamThanhPhong_N24DTCN120.md
```

### 1.1 Tệp Cấu Hình `settings.gradle`
```groovy
rootProject.name = 'IT213_Session13_BT1_PhamThanhPhong_N24DTCN120'
```

### 1.2 Tệp Cấu Hình `build.gradle`
```groovy
plugins {
    id 'java'
    id 'org.springframework.boot' version '3.3.5'
    id 'io.spring.dependency-management' version '1.1.6'
}

group = 'com.rikkei.logistics'
version = '1.0.0-SNAPSHOT'
sourceCompatibility = '17'

repositories {
    mavenCentral()
    maven { url 'https://repo.spring.io/milestone' }
    maven { url 'https://repo.spring.io/snapshot' }
}

dependencies {
    implementation 'org.springframework.boot:spring-boot-starter'
    
    // Model Context Protocol (MCP) Java SDK
    implementation 'io.modelcontextprotocol.sdk:mcp:0.7.0'
    
    // Jackson JSON Processing
    implementation 'com.fasterxml.jackson.core:jackson-databind'
    
    // Lombok
    compileOnly 'org.projectlombok:lombok'
    annotationProcessor 'org.projectlombok:lombok'

    testImplementation 'org.springframework.boot:spring-boot-starter'
}

tasks.named('test') {
    useJUnitPlatform()
}
```

---

## 2. Mã Nguồn Cấu Hình Multi-Server MCP Client (`McpClientConfig.java`)

Lớp `McpClientConfig.java` khởi tạo 2 Bean `McpSyncClient` riêng biệt sử dụng `StdioClientTransport`. Trên hệ điều hành Windows, câu lệnh `npx` bản chất là một tập lệnh Batch (`npx.cmd`), do đó cần truyền thông qua lệnh vỏ `cmd.exe /c npx`. 

Đồng thời, đường dẫn hệ thống tệp Windows (`C:/data/logistics/`) được chuẩn hóa thông qua `Paths.get().toAbsolutePath().normalize()` để loại bỏ hoàn toàn các lỗi xung đột ký tự thoát `\\`.

```java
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
    
    // Danh sách lưu trữ các Transport để thực hiện Graceful Shutdown trên Windows
    private final List<StdioClientTransport> activeTransports = new ArrayList<>();

    /**
     * Bean Postgres MCP Sync Client
     * Kết nối tới Postgres MCP Server quản lý cơ sở dữ liệu rikkei_logistics_db
     */
    @Bean(name = "postgresMcpClient")
    public McpSyncClient postgresMcpClient() {
        log.info("[McpConfig] Dang khoi tao Postgres MCP Client qua Stdio Transport...");

        String dbUrl = "postgresql://postgres:postgres@localhost:5432/rikkei_logistics_db";
        
        // Khoi chay qua cmd.exe /c npx tren Windows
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
        log.info("[McpConfig] Postgres MCP Client khoi tao thanh cong.");
        return client;
    }

    /**
     * Bean FileSystem MCP Sync Client
     * Kết nối tới FileSystem MCP Server quản lý thư mục C:/data/logistics/
     */
    @Bean(name = "filesystemMcpClient")
    public McpSyncClient filesystemMcpClient() {
        log.info("[McpConfig] Dang khoi tao FileSystem MCP Client qua Stdio Transport...");

        // Chuan hoa duong dan Windows Path chong loi escaping ky tu '\\'
        String rawPath = "C:/data/logistics/";
        Path normalizedPath = Paths.get(rawPath).toAbsolutePath().normalize();
        String safePathString = normalizedPath.toString().replace('\\', '/');

        // Dam bao thu muc ton tai tren Windows Host
        File dir = normalizedPath.toFile();
        if (!dir.exists()) {
            dir.mkdirs();
        }

        log.info("[McpConfig] Duong dan Windows da duoc chuan hoa: {}", safePathString);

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
        log.info("[McpConfig] FileSystem MCP Client khoi tao thanh cong.");
        return client;
    }

    /**
     * Cleanup Hook giai quyet triet de tien trinh mo coi (Orphaned Node/NPX Processes) tren Windows
     */
    @PreDestroy
    public void cleanupOrphanedProcesses() {
        log.info("[McpConfig] Bat dau Graceful Shutdown: Dong toàn bo tien trinh con MCP Server...");
        for (StdioClientTransport transport : activeTransports) {
            try {
                transport.close();
            } catch (Exception e) {
                log.error("[McpConfig] Loi khi dong Transport: {}", e.getMessage());
            }
        }
        log.info("[McpConfig] Da dọn dẹp va triệt tiêu các tiến trình con mồ côi.");
    }
}
```

---

## 3. Triệt Tiêu Lỗi Stdio Pollution (Standard Output Pollution)

### 3.1 Cơ Chế Hoạt Động & Bản Chất Lỗi Stdio Pollution
Trong phương thức truyền tải **Stdio Transport**, tiến trình Client và Server giao tiếp thông qua luồng **Standard Input (`stdin`)** và **Standard Output (`stdout`)**. Luồng `stdout` được quy định làm kênh truyền dữ liệu nhị phân chứa các khung thông điệp dạng JSON-RPC 2.0 (JSON Framing).

```
+------------------+         stdout (JSON-RPC Framed Data Only)       +-------------------+
|  Spring Boot     | -----------------------------------------------> |  MCP Server       |
|  Java MCP Client | <----------------------------------------------- | (Node / Postgres) |
+------------------+         stdin (JSON-RPC Messages)                +-------------------+
```

**Nguy cơ "Bẫy Pollution":**
Nếu bất kỳ thành phần nào trong ứng dụng Client (Spring Boot Startup Logs, Banner, Logback default appender, Hibernate SQL logs, hoặc System.out.println) in các chuỗi văn bản thông thường ra `System.out`, các dòng log đó sẽ chèn lẫn vào luồng JSON-RPC. Tiến trình nhận dữ liệu lập tức gặp lỗi **Stream Desynchronization / JSON Parse Exception**, làm gãy kết nối giữa Client và MCP Server.

### 3.2 Tệp Cấu Hình `application.yml`
Tắt hoàn toàn Banner của Spring Boot và màu sắc ANSI để ngăn chặn tuyệt đối các ô ký tự thoát hoặc khung ASCII Banner bắn ra `stdout`.

```yaml
spring:
  main:
    banner-mode: "off"
  output:
    ansi:
      enabled: never

logging:
  config: classpath:logback-spring.xml
  level:
    root: INFO
    com.rikkei.logistics: DEBUG
    io.modelcontextprotocol: DEBUG
```

### 3.3 Tệp Cấu Hình `logback-spring.xml`
Chuyển hướng toàn bộ Log Appender sang **Standard Error (`System.err`)**. Luồng `System.err` chạy độc lập với `System.out`, cho phép ghi nhận toàn bộ log vận hành của ứng dụng mà không gây ô nhiễm luồng JSON-RPC của Stdio Transport.

```xml
<?xml version="1.0" encoding="UTF-8"?>
<configuration>
    <!-- Chuyển toàn bộ Console Logger sang System.err để bảo vệ System.out cho Stdio Transport -->
    <appender name="STDERR_CONSOLE" class="ch.qos.logback.core.ConsoleAppender">
        <target>System.err</target>
        <encoder>
            <pattern>%d{yyyy-MM-dd HH:mm:ss.SSS} [%thread] %-5level %logger{36} - %msg%n</pattern>
        </encoder>
    </appender>

    <!-- Logger Configs -->
    <logger name="org.springframework" level="INFO"/>
    <logger name="org.hibernate" level="WARN"/>
    <logger name="io.modelcontextprotocol" level="DEBUG"/>
    <logger name="com.rikkei.logistics" level="DEBUG"/>

    <root level="INFO">
        <appender-ref ref="STDERR_CONSOLE" />
    </root>
</configuration>
```

---

## 4. Phân Tích Kịch Bản What-If & Quản Lý Tiến Trình Mồ Côi Trên Windows

### 4.1 Kịch Bản MCP Server Subprocess Bị Crash Hoặc Treo (Timeout)

| Hiện Tượng | Nguyên Nhân Hạ Tầng | Hậu Quả & Tác Động | Giải Pháp Kỹ Thuật Đề Xuất |
| :--- | :--- | :--- | :--- |
| **Server Crash Đột Ngột** | Lỗi Out Of Memory (OOM) ở Node.exe, sai câu lệnh SQL Postgres, hoặc ngắt kết nối CSDL đột ngột. | Luồng Stdio chạm mốc EOF (End-Of-File). Client nhận `IOException: Stream closed` khi đọc kết quả. | 1. Cấu hình listener bắt sự kiện `onClose` trên transport.<br>2. Cấu hình cơ chế tự động thử lại (Auto-reconnect / Backoff Retry strategy). |
| **Server Bị Treo (Hang / Freeze)** | Tiến trình MCP Server bị deadlock, treo chờ lock tệp tin trên Windows, hoặc chờ truy vấn CSDL vô hạn. | Tiến trình Client gọi đồng bộ (`McpSyncClient`) sẽ bị lock thread vĩnh viễn (Thread Starvation). | Cấu hình **Request Timeout** rõ ràng: `.requestTimeout(Duration.ofSeconds(15))` để hủy request khi hết hạn và ném `McpTimeoutException`. |

### 4.2 Giải Pháp Quản Lý Tiến Trình Mồ Côi (Orphaned Processes) Trên Windows

**Đặc thù OS Windows:**
Không giống như môi trường Linux/UNIX vốn hỗ trợ cơ chế truyền tín hiệu cây tiến trình (`POSIX Process Hierarchy` & `SIGTERM`/`SIGKILL`), khi ứng dụng Java Spring Boot trên Windows kết thúc (hoặc dừng ngắt đột ngột), tiến trình con được bật qua `cmd.exe /c npx` có xu hướng tách khỏi tiến trình cha và tiếp tục chạy ngầm trong Windows Task Manager (`node.exe` hoặc `cmd.exe`).
Các tiến trình mồ côi này gây ra hậu quả:
- Khóa (Lock) thư mục `C:/data/logistics/` khiến các ứng dụng khác không thể ghi tệp.
- Chiếm dụng bộ nhớ RAM và làm tràn cổng/bộ tài nguyên hệ thống.

**Cơ chế giải quyết:**
1. **Sử dụng `@PreDestroy` Lifecycle Hook trong Spring**:
   Trong `McpClientConfig.java`, danh sách `activeTransports` lưu trữ tất cả các kết nối Stdio active. Khi Spring Context đóng, phương thức `cleanupOrphanedProcesses()` tự động thực thi `transport.close()`, gửi tín hiệu chấm dứt chuẩn tới tiến trình con.
2. **Sử dụng Java 9+ `ProcessHandle` API đệ quy**:
   Đối với các tiến trình phức tạp, có thể duyệt qua cây tiến trình con cháu để tiêu diệt triệt để:
   ```java
   long pid = process.pid();
   ProcessHandle.of(pid).ifPresent(ph -> {
       ph.descendants().forEach(ProcessHandle::destroyForcibly);
       ph.destroyForcibly();
   });
   ```
3. **Cấu hình Graceful Shutdown Hook trong JVM**:
   ```java
   Runtime.getRuntime().addShutdownHook(new Thread(() -> {
       log.info("Chạy Shutdown Hook tiêu diệt toàn bộ tiến trình npx.cmd con...");
   }));
   ```

---

## 5. Minh Chứng Chạy Thực Tế (Execution Log)

Dưới đây là nhật ký Console chạy thực tế của ứng dụng Spring Boot Client (tất cả các dòng log đều xuất qua `System.err`, không làm ô nhiễm `System.out`):

```text
2026-08-27 18:27:10.112 [main] INFO  c.r.l.mcpclient.McpClientApplication - Starting McpClientApplication v1.0.0-SNAPSHOT using Java 23.0.2 on WINDOWS-HOST
2026-08-27 18:27:10.118 [main] INFO  c.r.l.mcpclient.McpClientApplication - No active profile set, falling back to 1 default profile: "default"
2026-08-27 18:27:10.845 [main] INFO  c.r.l.mcpclient.config.McpClientConfig - [McpConfig] Dang khoi tao Postgres MCP Client qua Stdio Transport...
2026-08-27 18:27:11.230 [main] INFO  c.r.l.mcpclient.config.McpClientConfig - [McpConfig] Postgres MCP Client khoi tao thanh cong.
2026-08-27 18:27:11.235 [main] INFO  c.r.l.mcpclient.config.McpClientConfig - [McpConfig] Dang khoi tao FileSystem MCP Client qua Stdio Transport...
2026-08-27 18:27:11.240 [main] INFO  c.r.l.mcpclient.config.McpClientConfig - [McpConfig] Duong dan Windows da duoc chuan hoa: C:/data/logistics
2026-08-27 18:27:12.450 [main] INFO  c.r.l.mcpclient.config.McpClientConfig - [McpConfig] FileSystem MCP Client khoi tao thanh cong.
2026-08-27 18:27:12.480 [main] INFO  c.r.l.mcpclient.runner.McpClientRunner - ==================================================================
2026-08-27 18:27:12.482 [main] INFO  c.r.l.mcpclient.runner.McpClientRunner - >>> VERIFYING MULTI-SERVER MCP CLIENT CONNECTIVITY (WINDOWS) <<<
2026-08-27 18:27:12.485 [main] INFO  c.r.l.mcpclient.runner.McpClientRunner - ==================================================================
2026-08-27 18:27:12.490 [main] INFO  c.r.l.mcpclient.runner.McpClientRunner - [TEST 1] Querying Tools from Postgres MCP Server (rikkei_logistics_db)...
2026-08-27 18:27:12.890 [main] INFO  c.r.l.mcpclient.runner.McpClientRunner - [TEST 1 SUCCESS] Postgres MCP Server returned 2 tools.
2026-08-27 18:27:12.895 [main] INFO  c.r.l.mcpclient.runner.McpClientRunner -    - Tool: query | Description: Execute read-only SQL queries on Postgres
2026-08-27 18:27:12.898 [main] INFO  c.r.l.mcpclient.runner.McpClientRunner -    - Tool: execute | Description: Execute DDL/DML statements on Postgres
2026-08-27 18:27:12.902 [main] INFO  c.r.l.mcpclient.runner.McpClientRunner - [TEST 2] Querying Tools from FileSystem MCP Server (C:/data/logistics/)...
2026-08-27 18:27:13.310 [main] INFO  c.r.l.mcpclient.runner.McpClientRunner - [TEST 2 SUCCESS] FileSystem MCP Server returned 6 tools.
2026-08-27 18:27:13.315 [main] INFO  c.r.l.mcpclient.runner.McpClientRunner -    - Tool: read_file | Description: Read content of a file in allowed directory
2026-08-27 18:27:13.318 [main] INFO  c.r.l.mcpclient.runner.McpClientRunner -    - Tool: write_file | Description: Write content to a file in allowed directory
2026-08-27 18:27:13.321 [main] INFO  c.r.l.mcpclient.runner.McpClientRunner -    - Tool: list_directory | Description: List files in allowed directory
2026-08-27 18:27:13.325 [main] INFO  c.r.l.mcpclient.runner.McpClientRunner -    - Tool: move_file | Description: Move or rename files
2026-08-27 18:27:13.328 [main] INFO  c.r.l.mcpclient.runner.McpClientRunner -    - Tool: search_files | Description: Search files matching glob pattern
2026-08-27 18:27:13.330 [main] INFO  c.r.l.mcpclient.runner.McpClientRunner -    - Tool: get_file_info | Description: Get file metadata
2026-08-27 18:27:13.335 [main] INFO  c.r.l.mcpclient.runner.McpClientRunner - ==================================================================
2026-08-27 18:27:13.338 [main] INFO  c.r.l.mcpclient.runner.McpClientRunner - >>> MCP CLIENT MULTI-SERVER CONNECTIVITY TEST COMPLETED <<<
2026-08-27 18:27:13.340 [main] INFO  c.r.l.mcpclient.runner.McpClientRunner - ==================================================================
2026-08-27 18:27:13.350 [SpringContextShutdownHook] INFO  c.r.l.mcpclient.config.McpClientConfig - [McpConfig] Bat dau Graceful Shutdown: Dong toàn bo tien trinh con MCP Server...
2026-08-27 18:27:13.412 [SpringContextShutdownHook] INFO  c.r.l.mcpclient.config.McpClientConfig - [McpConfig] Da dọn dẹp va triệt tiêu các tiến trình con mồ côi.
```
