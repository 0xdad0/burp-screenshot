package shot;

import org.junit.jupiter.api.Test;
import shot.core.*;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** Text copy (fenced blocks, header removal, raw vs markdown, separator, binary) and legacy settings keys. */
class TextCopyTest {
    private static byte[] b(String s) { return s.replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8); }

    private static final byte[] REQ = b("POST /login HTTP/1.1\nHost: shop.example.com\nCookie: session=abc\nX-Custom: 1\nContent-Type: application/json\n\n{\"user\":\"alice\",\"password\":\"hunter2\"}");
    private static final byte[] RES = b("HTTP/1.1 200 OK\nServer: nginx\nContent-Type: text/plain\n\nhello");

    @Test
    void fenceIsLongerThanAnyBacktickRun() {
        assertEquals("```", TextCopy.fence("plain"));
        assertEquals("```", TextCopy.fence("a `b` c"));
        assertEquals("````", TextCopy.fence("code ``` inside"));
        assertEquals("``````", TextCopy.fence("x `````  y ``` z"));
    }

    @Test
    void markdownBlocksWithProcessing() {
        Settings s = new Settings();
        s.prettyJson = true;
        s.maskEnabled = true;
        s.maskPatterns = List.of("(?<=\"password\": \")\\w+");
        String bar = "\u2588".repeat(7);
        String t = TextCopy.one(s, REQ, RES, TextCopy.Which.BOTH, null, List.of("x-custom"));
        assertEquals("```http\nPOST /login HTTP/1.1\nHost: shop.example.com\nContent-Type: application/json\n\n{\n  \"user\": \"alice\",\n  \"password\": \"" + bar + "\"\n}\n```\n"
                + "\n```http\nHTTP/1.1 200 OK\nServer: nginx\nContent-Type: text/plain\n\nhello\n```\n", t);
        assertFalse(t.contains("Cookie"), "profile list removes Cookie");
        assertFalse(t.contains("X-Custom"), "shared headers file entry removes X-Custom");
        assertTrue(TextCopy.one(s, REQ, RES, TextCopy.Which.RESPONSE, null, List.of()).startsWith("```http\nHTTP/1.1 200 OK"));
        byte[] tick = b("HTTP/1.1 200 OK\n\nuse ``` for code");
        assertTrue(TextCopy.one(s, REQ, tick, TextCopy.Which.RESPONSE, null, List.of()).startsWith("````http\n"));
        assertEquals("", TextCopy.one(s, REQ, null, TextCopy.Which.RESPONSE, null, List.of()), "missing response is skipped");
    }

    @Test
    void headingsRawAndUnprocessed() {
        Settings s = new Settings();
        s.textHeadings = true;
        s.requestLabel = "Richiesta";
        String md = TextCopy.one(s, REQ, RES, TextCopy.Which.REQUEST, null, List.of());
        assertTrue(md.startsWith("## Richiesta\n\n```http\nPOST /login"));
        s.textFormat = TextCopy.Format.RAW;
        String raw = TextCopy.one(s, REQ, RES, TextCopy.Which.BOTH, null, List.of());
        assertFalse(raw.contains("```") || raw.contains("##"));
        assertTrue(raw.contains("}\n\nHTTP/1.1 200 OK"), "blank line between request and response");
        s.textProcess = false;
        s.maskEnabled = true;
        s.prettyJson = true;
        String plain = TextCopy.one(s, REQ, RES, TextCopy.Which.REQUEST, null, List.of("x-custom"));
        assertTrue(plain.contains("Cookie: session=abc") && plain.contains("X-Custom: 1") && plain.contains("{\"user\":\"alice\",\"password\":\"hunter2\"}"));
    }

    @Test
    void perCaptureOverridesTruncateBinaryDecoded() throws Exception {
        Settings s = new Settings();
        s.maskEnabled = false;
        Overrides ov = new Overrides();
        Doc d = Prep.prepare(REQ, true, s, new Prep.Ctx(null, null, null, ov));
        int cookie = d.removed.stream().filter(r -> r.text().startsWith("Cookie")).findFirst().orElseThrow().idx();
        int host = d.lines.stream().filter(l -> l.text.startsWith("Host")).findFirst().orElseThrow().hdr;
        ov.setRemoved(true, cookie, false); // restore for this capture
        ov.setRemoved(true, host, true);    // remove for this capture
        String t = TextCopy.message(REQ, true, s, ov, List.of());
        assertTrue(t.contains("Cookie: session=abc") && !t.contains("Host:"));
        ov.pretty = true;
        assertTrue(TextCopy.message(REQ, true, s, ov, List.of()).contains("\n  \"user\": \"alice\""));

        Settings tr = new Settings();
        tr.textTruncate = true;
        tr.maxBodyLines = 2;
        byte[] many = b("HTTP/1.1 200 OK\n\nl1\nl2\nl3\nl4");
        assertEquals("HTTP/1.1 200 OK\n\nl1\nl2\n[... truncated ...]", TextCopy.message(many, false, tr, null, List.of()));
        tr.textTruncate = false;
        assertTrue(TextCopy.message(many, false, tr, null, List.of()).endsWith("l4"));

        byte[] head = b("HTTP/1.1 200 OK\nContent-Type: image/png\n\n");
        byte[] msg = new byte[head.length + 300];
        System.arraycopy(head, 0, msg, 0, head.length);
        assertTrue(TextCopy.message(msg, false, s, null, List.of()).endsWith("[binary 300 bytes]"));
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (GZIPOutputStream g = new GZIPOutputStream(bos)) { g.write("zipped text".getBytes(StandardCharsets.UTF_8)); }
        byte[] gh = b("HTTP/1.1 200 OK\nContent-Encoding: gzip\n\n");
        byte[] gz = new byte[gh.length + bos.size()];
        System.arraycopy(gh, 0, gz, 0, gh.length);
        System.arraycopy(bos.toByteArray(), 0, gz, gh.length, bos.size());
        assertTrue(TextCopy.message(gz, false, s, null, List.of()).endsWith("zipped text"));
    }

    @Test
    void multipleRowsAreSeparated() {
        assertEquals("one\n\n---\n\ntwo", TextCopy.many(List.of("one", "two")));
        assertEquals("only", TextCopy.many(List.of("only")));
    }

    @Test
    void legacyKeysAreIgnoredAndDropped() {
        String old = "{\"width\": 777, \"saveToObsidian\": true, \"obsidianAttachmentsFolder\": \"C:/v/att\", \"obsidianNote\": \"C:/v/n.md\","
                + " \"captionTemplate\": \"*Figure {fig}*\", \"figNext\": 9, \"highlightSelection\": false, \"statusTemplate\": \"x\", \"someFutureKey\": [1, 2]}";
        Settings s = Settings.fromJson(old);
        assertEquals(777, s.width);
        String saved = s.toJson();
        for (String k : new String[]{"bsidian", "captionTemplate", "figNext", "highlightSelection", "statusTemplate", "someFutureKey"})
            assertFalse(saved.contains(k), k);
        Profiles p = Profiles.load("{\"active\": \"A\", \"profiles\": {\"A\": " + old + "}}", null);
        assertEquals(777, p.active().width);
        assertEquals(saved, Settings.fromJson(saved).toJson());
        assertEquals(TextCopy.Format.MARKDOWN, Settings.fromJson("{}").textFormat, "Markdown is the default text format");
        assertTrue(Settings.fromJson("{}").textProcess);
    }
}
