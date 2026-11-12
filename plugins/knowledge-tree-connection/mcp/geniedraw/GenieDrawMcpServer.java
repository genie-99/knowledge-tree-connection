import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.io.IOException;

// MCP 클라이언트의 도구 호출을 GenieDrawTools의 Java 메서드에 연결한다.
public class GenieDrawMcpServer {
    public static void main(String[] args) {
        // 시작 1. Codex가 JAR를 실행하면 main이 시작된다. mcp.json의 env로 전달된 genieDraw 주소를 읽는다.
        // 주소가 빠졌으면 도구를 등록하기 전에 어떤 설정을 채워야 하는지 알린다.
        String baseUrl = System.getenv("GENIEDRAW_BASE_URL");
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalStateException("GENIEDRAW_BASE_URL에 genieDraw 서버 주소를 설정해 주세요.");
        }

        // 시작 2. Codex와 이 Java 프로그램 사이의 통신 방식을 정한다.
        // SDK는 표준 입력(stdin)에서 MCP 요청을 읽고 표준 출력(stdout)으로 응답을 보낸다.
        StdioServerTransportProvider transport =
                new StdioServerTransportProvider(McpJsonDefaults.getMapper());

        // 시작 3. McpSchema.Tool은 Codex가 볼 도구 설명이다. 이름, 용도, 입력 형식을 담아 build()한다.
        // 주소는 위에서 읽은 baseUrl을 쓰므로 Codex는 check_connection을 빈 입력 {}로 호출한다.
        McpSchema.Tool checkConnectionTool = McpSchema.Tool.builder()
                .name("check_connection")
                .description("genieDraw의 /api/cloud에 GET 요청을 보내 HTTP 상태 코드를 반환합니다.")
                .inputSchema(McpJsonDefaults.getMapper(), """
                        {"type": "object", "properties": {}, "additionalProperties": false}
                        """)
                .build();

        McpSchema.Tool listDrawingTool = McpSchema.Tool.builder()
                .name("list_drawings")
                .description("로컬 genieDraw에서 로그인한 사용자의 그림 목록을 조회합니다.")
                .inputSchema(McpJsonDefaults.getMapper(), """
                {"type":"object","properties":{},"additionalProperties":false}
                """)
                .build();

        McpSchema.Tool openDrawingTool = McpSchema.Tool.builder()
                .name("open_drawing")
                .description("목록에서 선택한 그림을 ID로 열어 내용을 읽습니다.")
                .inputSchema(McpJsonDefaults.getMapper(), """
                {
                  "type": "object",
                  "properties": {
                    "id": {"type": "string", "description": "list_drawings에서 받은 그림 ID"}
                  },
                  "required": ["id"],
                  "additionalProperties": false
                }
                """)
        .build();

        McpSchema.Tool addConceptTool = McpSchema.Tool.builder()
            .name("add_concept")
            .description("그림에 개념을 추가합니다. Notion 링크를 주면 해당 개념에 연결합니다.")
            .inputSchema(McpJsonDefaults.getMapper(), """
                    {
                        "type": "object",
                        "properties": {
                        "id": {
                            "type": "string",
                            "description": "list_drawings에서 받은 그림 ID"
                        },
                        "conceptId": {
                            "type": "string",
                            "description": "taxonomy.json에 저장된 개념 ID. 예: c1"
                        },
                        "label": {
                            "type": "string",
                            "description": "그림에 표시할 개념 이름. 예: TCP 재전송"
                        },
                        "notionUrl": {
                            "type": "string",
                            "description": "개념을 누르면 열릴 Notion 페이지 또는 블록 URL"
                        }
                        },
                        "required": ["id", "conceptId", "label"],
                        "additionalProperties": false
                    }
                    """)
            .build();

        McpSchema.Tool syncConceptPathTool = McpSchema.Tool.builder()
                .name("sync_concept_path")
                .description("taxonomy.json에서 선택한 과목 → 대단원 → 개념 경로의 노드와 가지를 그림에 반영합니다.")
                .inputSchema(McpJsonDefaults.getMapper(), """
                        {
                          "type": "object",
                          "properties": {
                            "id": {"type": "string", "minLength": 1, "description": "대상 그림 ID"},
                            "path": {
                              "type": "array", "minItems": 3, "maxItems": 3,
                              "description": "확정된 과목, 대단원, 개념 노드를 이 순서로 전달합니다. 하위 노드의 parentId는 직전 노드의 id입니다.",
                              "items": {
                                "type": "object",
                                "properties": {
                                  "id": {"type": "string", "minLength": 1},
                                  "name": {"type": "string", "minLength": 1},
                                  "type": {"type": "string", "enum": ["과목", "대단원", "개념"]},
                                  "parentId": {"type": ["string", "null"]}
                                },
                                "required": ["id", "name", "type"], "additionalProperties": false
                              }
                            }
                          },
                          "required": ["id", "path"], "additionalProperties": false
                        }
                        """)
                .build();

        McpSchema.Tool addConceptRelationTool = McpSchema.Tool.builder()
                .name("add_concept_relation")
                .description("공부 기록에 근거해 그림 속 두 개념을 방향이 있는 관계선으로 연결합니다. 같은 방향의 기존 관계는 갱신합니다.")
                .inputSchema(McpJsonDefaults.getMapper(), """
                        {
                          "type": "object",
                          "properties": {
                            "id": {"type": "string", "minLength": 1, "description": "대상 그림 ID"},
                            "fromConceptId": {"type": "string", "minLength": 1, "description": "출발 개념의 taxonomy ID"},
                            "toConceptId": {"type": "string", "minLength": 1, "description": "도착 개념의 taxonomy ID"},
                            "label": {"type": "string", "minLength": 1, "description": "출발 개념이 도착 개념과 어떻게 연결되는지 나타내는 짧은 말"},
                            "evidence": {"type": "string", "minLength": 1, "description": "이 관계를 뒷받침하는 공부 기록의 실제 구절"},
                            "sourceUrl": {"type": "string", "format": "uri", "description": "근거를 확인한 HTTPS 주소. 블록 링크는 # 뒤까지 전달하고, 주소가 없으면 생략합니다."}
                          },
                          "required": ["id", "fromConceptId", "toConceptId", "label", "evidence"],
                          "additionalProperties": false
                        }
                        """)
                .build();

        // 시작 4. 위 통신 방식으로 동기식 MCP 서버를 구성하고, 클라이언트에 알릴 서버 이름과 버전을 정한다.
        McpServer.sync(transport)
                .serverInfo("geniedraw", "0.2.0")
                // toolCall은 도구 설명과 실행할 코드를 연결한다. 화살표 오른쪽은 나중에 호출이 들어올 때 실행된다.
                .toolCall(checkConnectionTool, (exchange, request) -> {
                    // 호출 1. SDK가 check_connection 요청을 받으면 이 블록을 실행한다. result에는 이번 호출의 답을 담는다.
                    var result = McpSchema.CallToolResult.builder();
                    try {
                        // 여기서 Java가 genieDraw에 GET /api/cloud를 보낸다. status는 genieDraw가 돌려준 HTTP 상태 코드다.
                        int status = GenieDrawTools.checkConnection(baseUrl);
                        result.addTextContent("HTTP " + status);
                    } catch (IOException e) {
                        result.isError(true).addTextContent("genieDraw에서 HTTP 응답을 받지 못했습니다.");
                    } catch (IllegalArgumentException e) {
                        result.isError(true).addTextContent("GENIEDRAW_BASE_URL에 올바른 HTTP 또는 HTTPS 주소를 설정해 주세요.");
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        result.isError(true).addTextContent("연결 확인이 중단되었습니다.");
                    }
                    // 호출 2. "HTTP 401" 같은 응답이나 위에서 처리한 오류를 완성해 SDK에 반환하면, SDK가 Codex에 전달한다.
                    return result.build();
                })
                .toolCall(listDrawingTool, (exchange, request) -> {
                    var result = McpSchema.CallToolResult.builder();
                    try {
                        // 1. 로그인하고, 쿠키가 담긴 client로 현재 사용자를 조회한다.
                        HttpClient client = GenieDrawTools.loginLocally(baseUrl);
                        HttpResponse<String> userResponse = GenieDrawTools.getCurrentUser(client, baseUrl);
                        if (userResponse.statusCode() != 200) {
                            return result.isError(true).addTextContent("사용자 조회 실패: HTTP " + userResponse.statusCode()).build();
                        }

                        // 2. 응답 본 문의 JSON에서 "userId" 값을 꺼낸다.
                        Map<?, ?> user = McpJsonDefaults.getMapper().readValue(userResponse.body(), Map.class);
                        if(!(user.get("userId") instanceof String userId) || userId.isBlank()) {
                            return result.isError(true).addTextContent("응답에 userId가 없습니다.").build();
                        }

                        // 3. 같은 client와 밤금 꺼낸 userID로 그림 목록을 요청
                        HttpResponse<String> drawings = GenieDrawTools.listDrawings(client, baseUrl, userId);
                        if(drawings.statusCode() != 200) {
                          return result.isError(true)
                                  .addTextContent("그림 목록 조회 실패: HTTP " + drawings.statusCode()).build();
                        }
                        result.addTextContent(drawings.body());
                    } catch (IOException | IllegalArgumentException e) {
                      result.isError(true).addTextContent("genieDraw 주소, 연결 또는 응답을 확인해 주세요.");
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        result.isError(true).addTextContent("조회가 중단됐습니다.");
                    }
                    return result.build();
                })
                .toolCall(openDrawingTool, (exchange, request) -> {
                    var result = McpSchema.CallToolResult.builder();

                    // 1. Codex가 보낸 입력에서 열고 싶은 그림의 ID를 꺼낸다.
                    Map<String, Object> arguments = request.arguments();
                    if (arguments == null || !(arguments.get("id") instanceof String drawingId)
                            || drawingId.isBlank()) {
                        return result.isError(true)
                                .addTextContent("그림 ID를 입력해 주세요.")
                                .build();
                    }

                    try {
                        // 2. 로그인 쿠키가 담긴 client로 현재 사용자를 조회한다.
                        HttpClient client = GenieDrawTools.loginLocally(baseUrl);
                        HttpResponse<String> userResponse = GenieDrawTools.getCurrentUser(client, baseUrl);
                        if (userResponse.statusCode() != 200) {
                            return result.isError(true)
                                    .addTextContent("사용자 조회 실패: HTTP " + userResponse.statusCode())
                                    .build();
                        }

                        Map<?, ?> user = McpJsonDefaults.getMapper().readValue(userResponse.body(), Map.class);
                        if (!(user.get("userId") instanceof String userId) || userId.isBlank()) {
                            return result.isError(true)
                                    .addTextContent("응답에 userId가 없습니다.")
                                    .build();
                        }

                        // 3. 같은 client로 사용자가 선택한 그림 하나를 연다.
                        HttpResponse<String> drawing =
                                GenieDrawTools.openDrawing(client, baseUrl, userId, drawingId);
                        if (drawing.statusCode() != 200) {
                            return result.isError(true)
                                    .addTextContent("그림 열기 실패: HTTP " + drawing.statusCode())
                                    .build();
                        }

                        result.addTextContent(drawing.body());
                    } catch (IOException | IllegalArgumentException e) {
                        result.isError(true).addTextContent("genieDraw 주소, 연결 또는 응답을 확인해 주세요.");
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        result.isError(true).addTextContent("조회가 중단됐습니다.");
                    }

                    return result.build();
                })
                .toolCall(addConceptTool, (exchange, request) -> {
                    var result = McpSchema.CallToolResult.builder();
                    var argsMap = request.arguments();

                    if (argsMap == null
                            || !(argsMap.get("id") instanceof String drawingId) || drawingId.isBlank()
                            || !(argsMap.get("conceptId") instanceof String key) || key.isBlank()
                            || !(argsMap.get("label") instanceof String text) || text.isBlank()) {
                        return result.isError(true).addTextContent("id, conceptId, label을 입력해 주세요.").build();
                    }
                    String conceptId = key.strip();
                    String label = text.strip();

                    try {
                        // 1. 로그인한 계정으로 대상 그림의 최신 버전을 연다.
                        var drawing = openForEdit(baseUrl, drawingId);
                        var elements = drawing.elements();

                        // 2. 입력에 Notion 링크가 있으면 HTTPS 주소인지 확인한다.
                        String notionUrl;
                        try {
                            notionUrl = optionalHttpsUrl(argsMap, "notionUrl");
                        } catch (IllegalArgumentException e) {
                            return result.isError(true).addTextContent(e.getMessage()).build();
                        }

                        // 3. 기존 개념을 찾으면 그 요소의 ID와 위치를 유지한 채 링크를 바꾼다.
                        var updatedElements = new java.util.ArrayList<Object>(elements);
                        var random = java.util.concurrent.ThreadLocalRandom.current();
                        int existingIndex = -1;
                        double y = 40;

                        for (int i = 0; i < elements.size(); i++) {
                            if (!(elements.get(i) instanceof Map<?, ?> element)
                                    || Boolean.TRUE.equals(element.get("isDeleted"))) {
                                continue;
                            }

                            if (element.get("customData") instanceof Map<?, ?> data
                                    && conceptId.equals(data.get("knowledgeTreeConceptId"))) {
                                if (notionUrl == null || notionUrl.equals(element.get("link"))) {
                                    return result.addTextContent("이미 그림에 있는 개념입니다. 변경 없음: " + conceptId).build();
                                }

                                var changed = new java.util.LinkedHashMap<Object, Object>(element);
                                changed.put("link", notionUrl);

                                long version = element.get("version") instanceof Number n ? n.longValue() : 0L;
                                changed.put("version", version + 1);
                                changed.put("versionNonce", random.nextInt(1, Integer.MAX_VALUE));
                                changed.put("updated", System.currentTimeMillis());

                                updatedElements.set(i, changed);
                                existingIndex = i;
                                break;
                            }

                            if (element.get("y") instanceof Number top && element.get("height") instanceof Number height) {
                                y = Math.max(y, top.doubleValue() + Math.abs(height.doubleValue()) + 32);
                            }
                        }

                        // 4. 처음 보는 개념이면 새 텍스트를 만들고, 링크가 있으면 함께 넣는다.
                        if (existingIndex == -1) {
                            var node = new java.util.HashMap<String, Object>();
                            int longest = label.lines()
                                    .mapToInt(line -> line.codePointCount(0, line.length()))
                                    .max().orElse(1);

                            node.putAll(Map.of("type", "text", "id", java.util.UUID.randomUUID().toString(),
                                    "x", 40, "y", y, "width", 20.0 * longest, "height", 25.0 * label.lines().count(),
                                    "text", label, "originalText", label));
                            node.putAll(Map.of("fontFamily", 5, "fontSize", 20, "lineHeight", 1.25,
                                    "textAlign", "left", "verticalAlign", "top", "autoResize", true,
                                    "strokeColor", "#1e1e1e", "backgroundColor", "transparent", "opacity", 100));
                            node.putAll(Map.of("angle", 0, "strokeWidth", 1, "strokeStyle", "solid",
                                    "fillStyle", "solid", "roughness", 0, "locked", false));
                            node.putAll(Map.of("version", 1, "versionNonce", random.nextInt(1, Integer.MAX_VALUE),
                                    "seed", random.nextInt(1, Integer.MAX_VALUE), "updated", System.currentTimeMillis(),
                                    "isDeleted", false, "groupIds", java.util.List.of(), "boundElements", java.util.List.of(),
                                    "customData", Map.of("knowledgeTreeConceptId", conceptId)));

                            if (notionUrl != null) {
                                node.put("link", notionUrl);
                            }
                            updatedElements.add(node);
                        }

                        // 5. 읽어 온 그림의 버전으로 요소 목록을 저장한다.
                        drawing.save(baseUrl, updatedElements);

                        String message = existingIndex == -1 ? "개념을 추가했습니다: " : "기존 개념의 링크를 변경했습니다: ";
                        result.addTextContent(message + conceptId);
                    } catch (IllegalStateException e) {
                        result.isError(true).addTextContent(e.getMessage());
                    } catch (IOException | IllegalArgumentException e) {
                        result.isError(true).addTextContent("genieDraw 주소, 연결 또는 응답을 확인해 주세요.");
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        result.isError(true).addTextContent("개념 추가가 중단됐습니다.");
                    }
                    return result.build();
                })
                .toolCall(syncConceptPathTool, (exchange, request) -> syncConceptPath(baseUrl, request.arguments()))
                .toolCall(addConceptRelationTool, (exchange, request) -> addConceptRelation(baseUrl, request.arguments()))
                .toolCall(GenieDrawBatchRequest.tool(syncConceptPathTool, addConceptRelationTool),
                        (exchange, request) -> applyKnowledgeTree(baseUrl, request.arguments()))
                // 시작 4의 마지막 줄. 도구가 등록된 MCP 서버를 만든다.
                .build();
    }

    private static McpSchema.CallToolResult addConceptRelation(String baseUrl, Map<String, Object> arguments) {
        var result = McpSchema.CallToolResult.builder();
        try {
            if (arguments == null || !Set.of("id", "fromConceptId", "toConceptId", "label", "evidence", "sourceUrl")
                    .containsAll(arguments.keySet())) {
                throw new IllegalArgumentException("관계선 입력에는 id, fromConceptId, toConceptId, label, evidence와 선택 항목 sourceUrl을 사용해 주세요.");
            }
            String drawingId = requiredText(arguments, "id");
            String fromId = requiredText(arguments, "fromConceptId");
            String toId = requiredText(arguments, "toConceptId");
            String label = requiredText(arguments, "label");
            String evidence = requiredText(arguments, "evidence");
            String sourceUrl = optionalHttpsUrl(arguments, "sourceUrl");
            if (fromId.equals(toId)) {
                throw new IllegalArgumentException("fromConceptId와 toConceptId에 서로 다른 개념 ID를 입력해 주세요.");
            }

            var drawing = openForEdit(baseUrl, drawingId);
            var elements = new ArrayList<Object>(drawing.elements());
            String endpoints = fromId + " → " + toId;
            if (GenieDrawHierarchy.applyRelation(elements, fromId, toId, label, evidence, sourceUrl)) {
                drawing.save(baseUrl, elements);
                result.addTextContent("개념 관계선을 그림에 반영했습니다: " + endpoints);
            } else {
                result.addTextContent("이미 그림에 있는 개념 관계선입니다. 변경 없음: " + endpoints);
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            result.isError(true).addTextContent(e.getMessage());
        } catch (IOException e) {
            result.isError(true).addTextContent("genieDraw 주소, 연결 또는 응답을 확인해 주세요.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            result.isError(true).addTextContent("개념 관계선 반영이 중단됐습니다.");
        }
        return result.build();
    }

    static String requiredText(Map<?, ?> arguments, String field) {
        if (!(arguments.get(field) instanceof String value) || value.isBlank()) {
            throw new IllegalArgumentException(field + "에 비어 있지 않은 문자열을 입력해 주세요.");
        }
        return value.strip();
    }

    static String optionalHttpsUrl(Map<?, ?> arguments, String field) {
        if (!arguments.containsKey(field)) return null;
        if (!(arguments.get(field) instanceof String value) || value.isBlank()) {
            throw new IllegalArgumentException(field + "에 HTTPS 주소를 입력해 주세요.");
        }
        String url = value.strip();
        try {
            var uri = java.net.URI.create(url);
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getRawUserInfo() == null) {
                return url;
            }
        } catch (IllegalArgumentException ignored) {
            // URI의 파싱 오류에도 입력 필드 이름을 포함한 메시지를 돌려준다.
        }
        throw new IllegalArgumentException(field + "에 올바른 HTTPS 주소를 입력해 주세요.");
    }

    private static McpSchema.CallToolResult syncConceptPath(String baseUrl, Map<String, Object> arguments) {
        var result = McpSchema.CallToolResult.builder();
        if (arguments == null || !arguments.keySet().equals(Set.of("id", "path"))
                || !(arguments.get("id") instanceof String drawingId) || drawingId.isBlank()) {
            return result.isError(true).addTextContent("대상 그림의 id와 분류 경로 path를 입력해 주세요.").build();
        }

        try {
            var path = validatePath(arguments.get("path"));
            var drawing = openForEdit(baseUrl, drawingId);
            var elements = new ArrayList<Object>(drawing.elements());
            String label = path.get(0).get("name") + " → " + path.get(1).get("name") + " → " + path.get(2).get("name");
            if (GenieDrawHierarchy.apply(elements, path)) {
                drawing.save(baseUrl, elements);
                result.addTextContent("분류 경로를 그림에 반영했습니다: " + label);
            } else {
                result.addTextContent("이미 그림에 있는 분류 경로입니다. 변경 없음: " + label);
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            result.isError(true).addTextContent(e.getMessage());
        } catch (IOException e) {
            result.isError(true).addTextContent("genieDraw 주소, 연결 또는 응답을 확인해 주세요.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            result.isError(true).addTextContent("분류 경로 반영이 중단됐습니다.");
        }
        return result.build();
    }

    static List<Map<String, String>> validatePath(Object rawPath) {
        var types = List.of("과목", "대단원", "개념");
        if (!(rawPath instanceof List<?> nodes) || nodes.size() != types.size()) {
            throw new IllegalArgumentException("path에는 과목, 대단원, 개념 세 노드가 순서대로 필요합니다.");
        }
        var path = new ArrayList<Map<String, String>>();
        var ids = new HashSet<String>();
        String parentId = null;
        for (int i = 0; i < types.size(); i++) {
            String type = types.get(i);
            if (!(nodes.get(i) instanceof Map<?, ?> node)
                    || !Set.of("id", "type", "name", "parentId").containsAll(node.keySet())
                    || !type.equals(node.get("type"))
                    || !(node.get("id") instanceof String id) || id.isBlank()
                    || !(node.get("name") instanceof String name) || name.isBlank()) {
                throw new IllegalArgumentException("path의 " + (i + 1) + "번째에는 id, type, name을 갖는 " + type + " 노드가 필요합니다.");
            }
            if (!ids.add(id)) {
                throw new IllegalArgumentException("path에 중복된 노드 ID가 있습니다: " + id);
            }
            if (!Objects.equals(parentId, node.get("parentId"))) {
                throw new IllegalArgumentException(type + " 노드의 parentId가 올바르지 않습니다. 기대값: " + parentId);
            }
            var item = new LinkedHashMap<String, String>();
            item.put("id", id);
            item.put("name", name);
            item.put("type", type);
            item.put("parentId", parentId);
            path.add(item);
            parentId = id;
        }
        return path;
    }

    private static McpSchema.CallToolResult applyKnowledgeTree(String baseUrl, Map<String, Object> arguments) {
        var result = McpSchema.CallToolResult.builder();
        boolean saved = false;
        try {
            var request = GenieDrawBatchRequest.parse(arguments);
            var drawing = openForEdit(baseUrl, request.drawingId());
            var elements = new ArrayList<Object>(drawing.elements());
            var changes = GenieDrawBatch.apply(elements, request.paths(), request.relations(), request.notionUrls());
            long verifiedRevision = drawing.revision();
            if (Boolean.TRUE.equals(changes.get("changed"))) {
                drawing.save(baseUrl, elements);
                saved = true;
                var reopened = readDrawing(drawing.client(), baseUrl, drawing.userId(), drawing.id());
                var remaining = GenieDrawBatch.apply(new ArrayList<>(reopened.elements()),
                        request.paths(), request.relations(), request.notionUrls());
                if (Boolean.TRUE.equals(remaining.get("changed")) || reopened.revision() <= drawing.revision()) {
                    throw new IllegalStateException("다시 읽은 그림에서 요청한 변경이나 새 버전을 확인할 수 없습니다.");
                }
                verifiedRevision = reopened.revision();
            }
            var summary = new LinkedHashMap<>(changes);
            summary.put("drawingId", drawing.id());
            summary.put("verifiedRevision", verifiedRevision);
            result.addTextContent(McpJsonDefaults.getMapper().writeValueAsString(summary));
        } catch (IllegalArgumentException | IllegalStateException | IOException e) {
            String message = e instanceof IOException ? "genieDraw의 연결과 응답을 확인해 주세요." : e.getMessage();
            result.isError(true).addTextContent((saved ? "저장은 성공했지만 검증하지 못했습니다. " : "") + message);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            result.isError(true).addTextContent(saved ? "저장 후 재조회가 중단됐습니다." : "일괄 반영이 중단됐습니다.");
        }
        return result.build();
    }

    // 읽을 때 받은 revision을 저장할 때 다시 보내서, 다른 편집이 먼저 저장되면 충돌을 알린다.
    private record EditableDrawing(HttpClient client, String userId, String id, long revision,
                                   Map<String, Object> scene, List<?> elements) {
        void save(String baseUrl, List<Object> updatedElements) throws IOException, InterruptedException {
            var updatedScene = new LinkedHashMap<>(scene);
            updatedScene.put("elements", updatedElements);
            var saved = GenieDrawTools.saveDrawing(client, baseUrl, userId, id, revision,
                    updatedScene, UUID.randomUUID().toString());
            if (saved.statusCode() == 409) {
                throw new IllegalStateException("그림 버전이 바뀌었습니다. 다시 호출해 주세요.");
            }
            if (saved.statusCode() != 200) {
                throw new IllegalStateException("그림 저장 실패: HTTP " + saved.statusCode());
            }
        }
    }

    private static EditableDrawing openForEdit(String baseUrl, String drawingId) throws IOException, InterruptedException {
        var mapper = McpJsonDefaults.getMapper();
        var client = GenieDrawTools.loginLocally(baseUrl);
        var response = GenieDrawTools.getCurrentUser(client, baseUrl);
        if (response.statusCode() != 200) {
            throw new IllegalStateException("사용자 조회 실패: HTTP " + response.statusCode());
        }
        Map<?, ?> user = mapper.readValue(response.body(), Map.class);
        if (user == null || !(user.get("userId") instanceof String userId) || userId.isBlank()) {
            throw new IllegalStateException("사용자 응답에 userId가 없습니다.");
        }
        return readDrawing(client, baseUrl, userId, drawingId);
    }

    private static EditableDrawing readDrawing(HttpClient client, String baseUrl, String userId, String drawingId)
            throws IOException, InterruptedException {
        var mapper = McpJsonDefaults.getMapper();
        var opened = GenieDrawTools.openDrawing(client, baseUrl, userId, drawingId);
        if (opened.statusCode() != 200) {
            throw new IllegalStateException("그림 열기 실패: HTTP " + opened.statusCode());
        }
        Map<?, ?> body = mapper.readValue(opened.body(), Map.class);
        if (body == null || !(body.get("value") instanceof Map<?, ?> drawing) || !drawingId.equals(drawing.get("id"))
                || !(drawing.get("revision") instanceof Number revision) || !(drawing.get("scene") instanceof Map<?, ?> scene)
                || !(scene.get("elements") instanceof List<?> elements) || !(scene.get("appState") instanceof Map<?, ?>)
                || !(scene.get("files") instanceof Map<?, ?>)) {
            throw new IllegalStateException("그림 응답에서 revision과 scene을 확인할 수 없습니다.");
        }
        var sceneFields = new LinkedHashMap<String, Object>();
        scene.forEach((key, value) -> sceneFields.put((String) key, value));
        return new EditableDrawing(client, userId, drawingId, revision.longValue(), sceneFields, elements);
    }
}
