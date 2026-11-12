"""Compare real Java MCP tool calls against an in-memory, loopback-only genieDraw fixture."""

import argparse
import base64
import json
import os
import select
import subprocess
import tempfile
import threading
import time
from collections import Counter, defaultdict
from contextlib import contextmanager
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
JAR = ROOT / "plugins/knowledge-tree-connection/mcp/geniedraw/geniedraw-mcp.jar"
BOARD_ID = "00000000-0000-4000-8000-000000000001"
BATCH = "apply_knowledge_tree"


def compact(value):
    return json.dumps(value, separators=(",", ":"), ensure_ascii=False)


def load_input(limit, with_links):
    taxonomy = json.loads((ROOT / "data/taxonomy.json").read_text())
    nodes = {n["id"]: n for n in taxonomy["nodes"]}
    concepts = [n for n in nodes.values() if n["type"] == "개념"][:limit]
    ids = {n["id"] for n in concepts}
    paths = []
    for concept in concepts:
        unit = nodes[concept["parentId"]]
        paths.append([nodes[unit["parentId"]], unit, concept])
    relations = [r for r in taxonomy["relations"]
                 if r["fromConceptId"] in ids and r["toConceptId"] in ids]
    data = {"id": BOARD_ID, "paths": paths, "relations": relations}
    if with_links:
        index = json.loads((ROOT / "data/coding-study-index.json").read_text())
        data["notionUrls"] = {c["id"]: c["link"] for c in index["concepts"]
                              if c["id"] in ids and c.get("link")}
    return data


class Cloud(HTTPServer):
    def reset(self):
        self.scene = {"elements": [], "appState": {"viewBackgroundColor": "#ffffff"}, "files": {}}
        self.revision = 1
        self.conflict_next_save = False
        self.lose_next_save = False
        self.calls = Counter()


class CloudHandler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def reply(self, status, value, cookie=False):
        data = compact(value).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        if cookie:
            self.send_header("Set-Cookie", "user=benchmark; Path=/")
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        if self.path == "/signin-with-chatgpt":
            self.server.calls["login"] += 1
            self.reply(200, {}, cookie=True)
        elif self.path == "/api/cloud" and self.headers.get("Cookie") == "user=benchmark":
            self.server.calls["identity"] += 1
            self.reply(200, {"userId": "benchmark"})
        else:
            self.reply(403, {})

    def do_POST(self):
        body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        cloud = self.server
        if (self.path != "/api/cloud" or self.headers.get("X-Workspace-User") != "benchmark"
                or self.headers.get("Cookie") != "user=benchmark" or body.get("id") != BOARD_ID):
            return self.reply(403, {})
        if body["op"] == "drawing:open":
            cloud.calls["open"] += 1
            return self.reply(200, {"value": {"id": BOARD_ID, "revision": cloud.revision,
                                              "scene": cloud.scene}})
        if body["op"] == "drawing:save":
            cloud.calls["save_attempt"] += 1
            if cloud.conflict_next_save:
                cloud.revision += 1
                cloud.scene["appState"]["concurrentEdit"] = True
                cloud.conflict_next_save = False
            if body["revision"] != cloud.revision:
                return self.reply(409, {})
            if cloud.lose_next_save:
                cloud.lose_next_save = False
            else:
                cloud.scene = body["scene"]
            cloud.revision += 1
            cloud.calls["save_ok"] += 1
            return self.reply(200, {"value": {"id": BOARD_ID, "revision": cloud.revision}})
        self.reply(400, {})


class Mcp:
    def __init__(self, proc):
        self.proc = proc
        self.request_id = 0

    def request(self, method, params, notify=False):
        msg = {"jsonrpc": "2.0", "method": method, "params": params}
        if not notify:
            self.request_id += 1
            msg["id"] = self.request_id
        self.proc.stdin.write((compact(msg) + "\n").encode())
        self.proc.stdin.flush()
        if notify:
            return
        while select.select([self.proc.stdout], [], [], 120)[0]:
            line = self.proc.stdout.readline()
            if not line:
                raise RuntimeError(f"MCP exited during {method} (status {self.proc.poll()})")
            answer = json.loads(line)
            if answer.get("id") == self.request_id:
                if "error" in answer:
                    raise RuntimeError(answer["error"])
                return answer["result"]
        raise TimeoutError(method)

    def call(self, name, arguments, metrics=None, expect_error=False):
        params = {"name": name, "arguments": arguments}
        response = self.request("tools/call", params)
        text = "\n".join(item["text"] for item in response["content"])
        if bool(response.get("isError")) != expect_error:
            raise AssertionError(f"{name}: {text[:500]}")
        if metrics is not None:
            metrics.record(compact(params), text)
        return text


@contextmanager
def session(cloud, jar):
    url = f"http://127.0.0.1:{cloud.server_port}"
    env = {**os.environ, "GENIEDRAW_BASE_URL": url, "NO_PROXY": "127.0.0.1"}
    with subprocess.Popen(["java", "-Xmx256m", "-jar", str(jar)], env=env,
                          stdin=subprocess.PIPE, stdout=subprocess.PIPE) as proc:
        try:
            mcp = Mcp(proc)
            mcp.request("initialize", {"protocolVersion": "2025-06-18", "capabilities": {},
                                       "clientInfo": {"name": "knowledge-tree-benchmark", "version": "1"}})
            mcp.request("notifications/initialized", {}, notify=True)
            yield mcp
        finally:
            proc.terminate()
            try:
                proc.wait(timeout=3)
            except subprocess.TimeoutExpired:
                proc.kill()


class Metrics:
    def __init__(self, cloud):
        self.cloud = cloud
        self.start_calls = cloud.calls.copy()
        self.start_time = time.perf_counter()
        self.calls = []
        self.results = []

    def record(self, call, result):
        self.calls.append(call)
        self.results.append(result)

    def finish(self):
        return {"tools_call": len(self.calls), "http": dict(self.cloud.calls - self.start_calls),
                "seconds": round(time.perf_counter() - self.start_time, 3),
                "call_utf8_bytes": sum(len(s.encode()) for s in self.calls),
                "result_utf8_bytes": sum(len(s.encode()) for s in self.results)}


def graph(scene):
    # Resolve generated Excalidraw IDs to taxonomy IDs. Count repeated records as duplicates.
    elements = {e["id"]: e for e in scene["elements"]}
    assert len(elements) == len(scene["elements"])
    assert all(not e.get("isDeleted") for e in elements.values())
    assert scene["files"] == {} and scene["appState"] == {"viewBackgroundColor": "#ffffff"}
    facts = Counter()
    for e in elements.values():
        d = e["customData"]
        if e.get("containerId"):
            parent = elements[e["containerId"]]
            assert {"type": "text", "id": e["id"]} in parent["boundElements"]
            assert parent["customData"]["knowledgeTreeRelationLabel"] == e["originalText"]
            facts[("caption", parent["customData"]["knowledgeTreeFromConceptId"],
                   parent["customData"]["knowledgeTreeToConceptId"], e["originalText"])] += 1
        elif e["type"] == "text":
            assert (d.get("knowledgeTreeConceptId") == d["knowledgeTreeNodeId"]
                    if d["knowledgeTreeNodeType"] == "개념" else "knowledgeTreeConceptId" not in d)
            facts[("node", d["knowledgeTreeNodeId"], d["knowledgeTreeNodeType"],
                   e["originalText"], e.get("link"))] += 1
        else:
            assert e["type"] == "arrow"
            start, end = (elements[e[key]["elementId"]] for key in ("startBinding", "endBinding"))
            assert all({"type": "arrow", "id": e["id"]} in n["boundElements"] for n in (start, end))
            endpoints = (start["customData"]["knowledgeTreeNodeId"], end["customData"]["knowledgeTreeNodeId"])
            if d["knowledgeTreeRelationType"] == "parent-child":
                assert endpoints == (d["knowledgeTreeParentId"], d["knowledgeTreeChildId"])
                facts[("branch", *endpoints)] += 1
            else:
                assert d["knowledgeTreeRelationType"] == "concept-relation"
                assert endpoints == (d["knowledgeTreeFromConceptId"], d["knowledgeTreeToConceptId"])
                facts[("relation", *endpoints, d["knowledgeTreeRelationLabel"],
                       d["knowledgeTreeEvidence"], e.get("link"))] += 1
    return facts


def expected_graph(data):
    facts = set()
    links = data.get("notionUrls", {})
    for path in data["paths"]:
        for n in path:
            facts.add(("node", n["id"], n["type"], n["name"], links.get(n["id"])))
            if n["parentId"] is not None:
                facts.add(("branch", n["parentId"], n["id"]))
    for r in data["relations"]:
        edge = (r["fromConceptId"], r["toConceptId"], r["label"])
        facts.add(("relation", *edge, r["evidence"], r.get("sourceUrl")))
        facts.add(("caption", *edge))
    return Counter(facts)


def check_graph(scene, expected):
    actual = graph(scene)
    if actual != expected:
        raise AssertionError(f"missing={list((expected-actual).items())[:2]}, "
                             f"unexpected={list((actual-expected).items())[:2]}")


def check_summary(text, data, revision, changed):
    expected = {"drawingId": BOARD_ID, "changed": changed, "verifiedRevision": revision,
                "pathsChanged": len(data["paths"]) if changed else 0,
                "relationsChanged": len(data["relations"]) if changed else 0,
                "linksChanged": len(data.get("notionUrls", {})) if changed else 0}
    actual = json.loads(text)
    assert all(actual[k] == v for k, v in expected.items()), actual


def run_benchmark(cloud, jar, data):
    measures = {}
    report = {}

    @contextmanager
    def phase(name):
        m = measures[name] = Metrics(cloud)
        yield m
        report[name] = m.finish()

    expected = expected_graph(data)
    cloud.reset()
    with session(cloud, jar) as mcp:
        with phase("legacy_initial_open") as m:
            mcp.call("open_drawing", {"id": BOARD_ID}, m)
        with phase("legacy_edits") as m:
            for path in data["paths"]:
                mcp.call("sync_concept_path", {"id": BOARD_ID, "path": path}, m)
            for r in data["relations"]:
                mcp.call("add_concept_relation", {"id": BOARD_ID, **r}, m)
            for path in data["paths"]:
                concept = path[-1]
                url = data.get("notionUrls", {}).get(concept["id"])
                if url:
                    mcp.call("add_concept", {"id": BOARD_ID, "conceptId": concept["id"],
                                             "label": concept["name"], "notionUrl": url}, m)
        with phase("legacy_final_open") as m:
            opened = mcp.call("open_drawing", {"id": BOARD_ID}, m)
        check_graph(json.loads(opened)["value"]["scene"], expected)
    cloud.reset()
    with session(cloud, jar) as mcp:
        with phase("batch") as m:
            summary = mcp.call(BATCH, data, m)
        assert cloud.calls["save_ok"] == 1 and cloud.calls["open"] == 2
        check_summary(summary, data, cloud.revision, True)
        check_graph(cloud.scene, expected)
        before = compact(cloud.scene)
        revision = cloud.revision
        with phase("batch_replay") as m:
            replay = mcp.call(BATCH, data, m)
        assert compact(cloud.scene) == before and cloud.revision == revision
        assert report["batch_replay"]["http"].get("save_attempt", 0) == 0
        check_summary(replay, data, revision, False)

        cloud.reset()
        sample = {"id": BOARD_ID, "paths": data["paths"][:1], "relations": []}
        invalid = {**sample, "relations": [{"fromConceptId": sample["paths"][0][-1]["id"],
                                            "toConceptId": "missing", "label": "x", "evidence": "y"}]}
        mcp.call(BATCH, invalid, expect_error=True)
        assert cloud.calls["save_attempt"] == 0 and cloud.scene["elements"] == []
        cloud.conflict_next_save = True
        mcp.call(BATCH, sample, expect_error=True)
        assert cloud.calls["save_attempt"] == 1 and cloud.calls["save_ok"] == 0
        assert cloud.scene["elements"] == [] and cloud.scene["appState"]["concurrentEdit"]
        cloud.reset()
        cloud.lose_next_save = True
        mcp.call(BATCH, sample, expect_error=True)
        assert cloud.calls["open"] == 2 and cloud.calls["save_ok"] == 1 and cloud.scene["elements"] == []
    return report, measures, {"elements": len(expected), "batch_summary": summary,
                              "replay_summary": replay, "semantic_graph": "matches input in both runs",
                              "invalid_input": "no save attempted", "conflict": "concurrent edit preserved",
                              "incomplete_readback": "reported error after HTTP 200 save"}


def add_token_counts(report, measures, jar):
    # One tokenizer call per message; no boundary merges and no model, account or network.
    source = """import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.EncodingType;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
class Count {
    public static void main(String[] args) throws Exception {
        var encoding = Encodings.newLazyEncodingRegistry().getEncoding(EncodingType.O200K_BASE);
        var input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        for (String line; (line = input.readLine()) != null;) {
            var text = new String(Base64.getDecoder().decode(line), StandardCharsets.UTF_8);
            System.out.println(encoding.countTokensOrdinary(text));
        }
    }
}
"""
    groups = defaultdict(list)
    for name, m in measures.items():
        groups[(name, "call")].extend(m.calls)
        groups[(name, "result")].extend(m.results)
    lines = [base64.b64encode(s.encode()) for messages in groups.values() for s in messages]
    with tempfile.TemporaryDirectory() as tmp:
        path = Path(tmp) / "Count.java"
        path.write_text(source)
        out = subprocess.check_output(["java", "-Xmx512m", "-cp", str(jar), str(path)],
                                      input=b"\n".join(lines) + b"\n")
    counts = list(map(int, out.splitlines()))
    assert len(counts) == len(lines)
    offset = 0
    for (name, direction), messages in groups.items():
        report[name][direction + "_o200k_tokens"] = sum(counts[offset:offset + len(messages)])
        offset += len(messages)


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--jar", type=Path, default=JAR)
    p.add_argument("--limit", type=int, help="use only the first N concepts for a quick check")
    p.add_argument("--with-links", action="store_true", help="also apply concept URLs from the study index")
    p.add_argument("--jtokkit", type=Path, help="optional offline jtokkit JAR with o200k_base")
    args = p.parse_args()
    if args.limit is not None and args.limit < 1:
        p.error("--limit must be positive")
    if not __debug__:
        p.error("run without -O to enable behavioral checks")
    data = load_input(args.limit, args.with_links)
    with Cloud(("127.0.0.1", 0), CloudHandler) as cloud:
        thread = threading.Thread(target=cloud.serve_forever, daemon=True)
        thread.start()
        try:
            report, measures, checks = run_benchmark(cloud, args.jar, data)
        finally:
            cloud.shutdown()
            thread.join()
    cache = Path.home() / ".gradle/caches/modules-2/files-2.1/com.knuddels/jtokkit/1.1.0"
    tokenizer = args.jtokkit or next(cache.glob("*/jtokkit-1.1.0.jar"), None)
    if tokenizer:
        add_token_counts(report, measures, tokenizer)
    print(json.dumps({"paths": len(data["paths"]), "relations": len(data["relations"]),
                      "concept_links": len(data.get("notionUrls", {})), "phases": report,
                      "checks": checks, "tokenizer": "o200k_base" if tokenizer else None,
                      "payload_scope": "Compact UTF-8 tool name + arguments JSON and returned text, "
                                       "counted per message. Excludes tool schemas, JSON-RPC envelopes, "
                                       "conversation history and reasoning. No model usage or cache measured."},
                     ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
