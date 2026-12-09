package shot.burp;

import burp.api.montoya.BurpExtension;
import burp.api.montoya.MontoyaApi;
import shot.core.Profiles;
import shot.core.Settings;

import javax.swing.SwingUtilities;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/** Entry point: loads profiles (migrating the legacy single settings), registers the tab and the context menu. */
public class ScreenshotExtension implements BurpExtension {
    static final String KEY = "profiles.json", LEGACY_KEY = "settings.json";

    private MontoyaApi api;
    private volatile Profiles profiles = new Profiles();

    @Override
    public void initialize(MontoyaApi api) {
        this.api = api;
        api.extension().setName("Burp Screenshot");
        var prefs = api.persistence().preferences();
        profiles = Profiles.load(prefs.getString(KEY), prefs.getString(LEGACY_KEY));
        if (prefs.getString(KEY) == null) persist(); // migration written once
        api.userInterface().registerSuiteTab("Burp Screenshot", new SettingsPanel(this));
        api.userInterface().registerContextMenuItemsProvider(new Menu(this));
        api.extension().registerUnloadingHandler(this::unload);
        api.logging().logToOutput("Burp Screenshot loaded. Active profile: " + profiles.activeName());
    }

    /** One worker renders captures in click order; stopped when the extension is unloaded. */
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "burp-screenshot");
        t.setDaemon(true);
        return t;
    });
    private final Set<Window> windows = ConcurrentHashMap.newKeySet();

    /** Queues a render job; silently dropped once the extension is unloading. */
    void submit(Runnable job) {
        try { worker.execute(job); } catch (RejectedExecutionException ignored) { }
    }

    /** Remembers an open window so unloading the extension can close it. */
    void track(Window w) {
        windows.add(w);
        w.addWindowListener(new WindowAdapter() { @Override public void windowClosed(WindowEvent e) { windows.remove(w); } });
    }

    private void unload() {
        worker.shutdownNow();
        for (Window w : windows) SwingUtilities.invokeLater(w::dispose);
        windows.clear();
    }

    private volatile byte[][] last;

    /** Last request/response seen by a capture action (kept in memory only, for the settings tab tester). */
    byte[][] lastMessage() { return last; }

    void setLast(byte[] req, byte[] res) { last = new byte[][]{req, res}; }

    MontoyaApi api() { return api; }

    Profiles profiles() { return profiles; }

    /** Settings of the active profile (also used by the quick action). */
    Settings settings() { return profiles.active(); }

    /** Persists all profiles (also called after the figure counter changed). */
    synchronized void persist() {
        api.persistence().preferences().setString(KEY, profiles.toJson());
    }
}
