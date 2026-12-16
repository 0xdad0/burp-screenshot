package shot.burp;

import burp.api.montoya.http.message.HttpRequestResponse;
import burp.api.montoya.ui.contextmenu.ContextMenuEvent;
import burp.api.montoya.ui.hotkey.HotKeyEvent;
import burp.api.montoya.ui.contextmenu.ContextMenuItemsProvider;
import burp.api.montoya.ui.contextmenu.MessageEditorHttpRequestResponse;
import shot.core.*;

import javax.swing.*;
import java.awt.Component;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Context menu: "Screenshot request/response" (dialog), a quick variant using the active profile, and
 * "Screenshot mode..." which opens the interactive editor window (first row only when several are selected).
 */
final class Menu implements ContextMenuItemsProvider {
    private static final int MAX_ROWS = 25;
    private final ScreenshotExtension ext;

    private record Job(byte[] req, byte[] res, Map<String, String> ctx) {}

    Menu(ScreenshotExtension ext) { this.ext = ext; }

    /** The message(s) an action applies to: the open editor's message (plus its text selection) or the selected table rows. */
    private record Pick(List<HttpRequestResponse> items, Sel sel) {}

    private Pick pick(Optional<MessageEditorHttpRequestResponse> editor, List<HttpRequestResponse> selected) {
        List<HttpRequestResponse> items = new ArrayList<>();
        Sel sel = null;
        if (editor.isPresent()) {
            items.add(editor.get().requestResponse());
            sel = selection(editor.get());
        } else {
            for (HttpRequestResponse rr : selected) {
                if (rr != null && rr.request() != null && items.size() < MAX_ROWS) items.add(rr);
            }
        }
        return new Pick(items, sel);
    }

    /** Hotkey: opens the screenshot mode window for the message under focus (editor or the first selected row). */
    void screenshotMode(HotKeyEvent e) {
        Pick p = pick(e.messageEditorRequestResponse(), e.selectedRequestResponses());
        if (p.items().isEmpty()) {
            ext.api().logging().raiseInfoEvent("Burp Screenshot: select a message first");
            return;
        }
        Settings s = ext.settings();
        SwingUtilities.invokeLater(() -> edit(p.items(), s, Opts.from(s), p.sel()));
    }

    @Override
    public List<Component> provideMenuItems(ContextMenuEvent e) {
        Pick p = pick(e.messageEditorRequestResponse(), e.selectedRequestResponses());
        List<HttpRequestResponse> items = p.items();
        if (items.isEmpty()) return List.of();
        Sel fsel = p.sel();
        JMenuItem dialog = new JMenuItem("Screenshot request/response");
        dialog.addActionListener(a -> {
            CaptureDialog.Result r = CaptureDialog.show(ext.api().userInterface().swingUtils().suiteFrame(), ext.profiles(), fsel != null);
            if (r == null) return;
            ext.profiles().setActive(r.profile());
            Settings s = ext.profiles().active();
            if (r.saveAsDefault()) {
                Opts o = r.opts();
                if (o.width != null) s.width = o.width;
                if (o.showUrl != null) s.showUrl = o.showUrl;
                s.mode = o.mode; s.format = o.format; s.theme = o.theme; s.clipboard = o.clipboard; s.save = o.save;
            }
            ext.persist(); // also stores the active profile choice
            if (r.edit()) edit(items, s, r.opts(), fsel);
            else run(items, s, r.opts(), fsel);
        });
        JMenuItem quick = new JMenuItem("Screenshot request/response (quick, defaults)");
        quick.addActionListener(a -> run(items, ext.settings(), Opts.from(ext.settings()), fsel));
        JMenuItem edit = new JMenuItem("Screenshot mode...");
        edit.addActionListener(a -> edit(items, ext.settings(), Opts.from(ext.settings()), fsel));
        JMenu copy = new JMenu("Copy as text");
        for (var w : TextCopy.Which.values()) {
            JMenuItem mi = new JMenuItem(w == TextCopy.Which.REQUEST ? "Copy request" : w == TextCopy.Which.RESPONSE ? "Copy response" : "Copy request + response");
            mi.addActionListener(a -> copyText(items, w));
            copy.add(mi);
        }
        JMenu quickWidth = new JMenu("Screenshot (quick width)"); // one click per preset width, no dialog
        Settings qs = ext.settings();
        JMenuItem profileWidth = new JMenuItem("Profile width (" + qs.width + " px)");
        profileWidth.addActionListener(a -> run(items, ext.settings(), Opts.from(ext.settings()), fsel));
        quickWidth.add(profileWidth);
        for (int w : Settings.parseWidths(qs.quickWidths)) {
            JMenuItem mi = new JMenuItem(w + " px");
            mi.addActionListener(a -> {
                Opts o = Opts.from(ext.settings());
                o.width = w;
                run(items, ext.settings(), o, fsel);
            });
            quickWidth.add(mi);
        }
        return List.of(dialog, quick, quickWidth, edit, copy);
    }

    /** Selection range plus literal per-line fallback rules (used only when exact mapping is impossible). */
    private Sel selection(MessageEditorHttpRequestResponse me) {
        try {
            var range = me.selectionOffsets();
            if (range.isEmpty()) return null;
            boolean req = me.selectionContext() == MessageEditorHttpRequestResponse.SelectionContext.REQUEST;
            HttpRequestResponse rr = me.requestResponse();
            byte[] msg = req ? rr.request().toByteArray().getBytes() : rr.response().toByteArray().getBytes();
            int a = Math.max(0, range.get().startIndexInclusive()), b = Math.min(msg.length, range.get().endIndexExclusive());
            if (b <= a) return null;
            List<Rule> fb = new ArrayList<>();
            if (b - a <= 2000) {
                for (String line : new String(msg, a, b - a, StandardCharsets.UTF_8).split("\r?\n")) {
                    if (!line.isBlank() && fb.size() < 10) {
                        fb.add(new Rule(true, req ? Rule.Target.REQUEST : Rule.Target.RESPONSE, Rule.Scope.ANY, Pattern.quote(line.strip()), "", 0));
                    }
                }
            }
            return new Sel(req, a, b, fb);
        } catch (RuntimeException ex) {
            ext.api().logging().logToError("Selection ignored: " + ex);
            return null;
        }
    }

    /** Snapshot of the bytes and name placeholders of one row (taken on the calling thread). */
    private Job job(HttpRequestResponse rr) {
        byte[] req = rr.request().toByteArray().getBytes();
        byte[] res = rr.hasResponse() && rr.response() != null ? rr.response().toByteArray().getBytes() : null;
        String host = rr.httpService() != null ? rr.httpService().host() : rr.request().httpService().host();
        Map<String, String> ctx = Names.ctx(LocalDateTime.now(), host, rr.request().method(), rr.request().path());
        String elapsed = "";
        try {
            var t = rr.timingData();
            if (t.isPresent() && t.get().timeBetweenRequestSentAndEndOfResponse() != null)
                elapsed = t.get().timeBetweenRequestSentAndEndOfResponse().toMillis() + " ms";
        } catch (RuntimeException ignored) { }
        ctx.put("elapsed", elapsed);
        var svc = rr.httpService() != null ? rr.httpService() : rr.request().httpService();
        ctx.put("url", (svc.secure() ? "https" : "http") + "://" + svc.host() + ":" + svc.port() + rr.request().path()); // complete, as Caido shows it
        ext.setLast(req, res);
        return new Job(req, res, ctx);
    }

    /** Opens the editor window for the first selected row (a window per row would be unmanageable; says so in the log). */
    private void edit(List<HttpRequestResponse> items, Settings s, Opts o, Sel sel) {
        if (items.size() > 1) ext.api().logging().logToOutput("Burp Screenshot: " + items.size() + " rows selected, editor opened for the first one only");
        Job j = job(items.get(0));
        String profile = ext.profiles().activeName();
        EditorWindow w = new EditorWindow(ext.api().userInterface().swingUtils().suiteFrame(), profile, s, j.req(), j.res(), j.ctx(), o,
                o.highlightSelection ? sel : null, ext::persist, m -> ext.api().logging().logToOutput("Burp Screenshot: " + m));
        ext.track(w);
        w.setVisible(true);
    }

    /** Text of the selected rows (processed like the screenshot, per the active profile) to the clipboard, rows separated by a rule. */
    private void copyText(List<HttpRequestResponse> items, TextCopy.Which which) {
        Settings s = ext.settings();
        List<String> notes = new ArrayList<>();
        List<String> shared = HeaderFilter.readShared(s.sharedHeadersFile, notes);
        List<String> rows = new ArrayList<>();
        for (HttpRequestResponse rr : items) {
            Job j = job(rr);
            String t = TextCopy.one(s, j.req(), j.res(), which, null, shared);
            if (!t.isBlank()) rows.add(t);
        }
        for (String n : notes) ext.api().logging().logToOutput("Burp Screenshot: " + n);
        if (rows.isEmpty()) { ext.api().logging().raiseInfoEvent("Burp Screenshot: nothing to copy (message missing)"); return; }
        ext.api().logging().raiseInfoEvent("Burp Screenshot: " + Output.copyText(TextCopy.many(rows)));
    }

    private void run(List<HttpRequestResponse> items, Settings s, Opts o, Sel sel) {
        Sel use = o.highlightSelection ? sel : null;
        List<Job> jobs = new ArrayList<>();
        for (HttpRequestResponse rr : items) jobs.add(job(rr)); // snapshot on the calling thread, render off the EDT
        ext.submit(() -> {
            for (Job j : jobs) {
                try {
                    o.notes.clear();
                    var img = ShotRenderer.render(j.req(), j.res(), s, o, null, use, j.ctx());
                    String status = Output.deliver(img, s, o, j.ctx());
                    if (s.embedClipboard) ext.persist(); // the figure counter moved
                    for (String n : o.notes) ext.api().logging().logToOutput("Burp Screenshot: " + n);
                    ext.api().logging().raiseInfoEvent("Burp Screenshot: " + status);
                } catch (Exception ex) {
                    ext.api().logging().raiseErrorEvent("Burp Screenshot failed: " + ex);
                    ext.api().logging().logToError("Burp Screenshot failed", ex);
                }
            }
        });
    }
}
