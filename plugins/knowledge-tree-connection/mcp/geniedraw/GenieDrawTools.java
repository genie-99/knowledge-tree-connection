import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import io.modelcontextprotocol.json.McpJsonDefaults;

// MCP 서버에서 받은 기본 주소로 genieDraw에 HTTP 요청을 보낸다.
public class GenieDrawTools {

    // 로그인 쿠키 없이 연결을 확인한다. 401도 서버가 응답한 것이므로 상태 코드를 그대로 반환한다.
    static int checkConnection(String baseUrl) throws IOException, InterruptedException {
        URI url = URI.create(baseUrl).resolve("/api/cloud");
        HttpRequest request = HttpRequest.newBuilder(url).GET().build();
        HttpClient client = HttpClient.newHttpClient();
        HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
        return response.statusCode();
    }

    // 로컬 로그인 응답의 쿠키를 보관한다. 다음 요청에서 그 쿠키를 쓰도록 같은 client를 반환한다.
    static HttpClient loginLocally(String baseUrl) throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder()
                .cookieHandler(new CookieManager())
                .build();

        URI loginUrl = URI.create(baseUrl).resolve("/signin-with-chatgpt");
        HttpRequest request = HttpRequest.newBuilder(loginUrl).GET().build();
        client.send(request, HttpResponse.BodyHandlers.discarding());
        return client;
    }

    // 같은 client로 현재 사용자를 조회하고 상태 코드와 사용자 JSON 본문을 반환한다.
    static HttpResponse<String> getCurrentUser(HttpClient client, String baseUrl) throws IOException, InterruptedException {
        URI userUrl = URI.create(baseUrl).resolve("/api/cloud");
        HttpRequest request = HttpRequest.newBuilder(userUrl).GET().build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    static HttpResponse<String> listDrawings(HttpClient client, String baseUrl, String userId) throws IOException, InterruptedException {
      URI url = URI.create(baseUrl).resolve("/api/cloud");
      String body = """
                {"op":"drawing:list","trashed":false}
                """;
      HttpRequest request = HttpRequest.newBuilder(url)
              .header("Content-Type", "application/json")
              .header("X-workspace-User", userId)
              .POST(HttpRequest.BodyPublishers.ofString(body))
              .build();

      return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    static HttpResponse<String> openDrawing(HttpClient client, String baseUrl, String userId, String drawingId) throws IOException, InterruptedException {
      URI url = URI.create(baseUrl).resolve("/api/cloud");
      String body = McpJsonDefaults.getMapper().writeValueAsString(
        Map.of("op", "drawing:open", "id", drawingId)
      );
      HttpRequest request = HttpRequest.newBuilder(url)
              .header("Content-Type", "application/json")
              .header("X-workspace-User", userId)
              .POST(HttpRequest.BodyPublishers.ofString(body))
              .build();

      return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
    static HttpResponse<String> saveDrawing(HttpClient client, String baseUrl, String userId, String drawingId, long revision, Map<String, Object> scene, String mutationId) throws IOException, InterruptedException {
        URI url = URI.create(baseUrl).resolve("/api/cloud");

        String body = McpJsonDefaults.getMapper().writeValueAsString(Map.of("op", "drawing:save",
                "id", drawingId,
                "revision", revision,
                "scene", scene,
                "mutationId", mutationId
        ));

        HttpRequest request = HttpRequest.newBuilder(url)
                .header("Content-Type", "application/json")
                .header("X-Workspace-User", userId)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
