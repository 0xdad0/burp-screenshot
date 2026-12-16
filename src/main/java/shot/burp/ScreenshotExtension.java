package shot.burp;

import burp.api.montoya.BurpExtension;
import burp.api.montoya.MontoyaApi;
import burp.api.montoya.core.Registration;
import burp.api.montoya.ui.hotkey.HotKey;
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
    static final String HOTKEY_NAME = "Burp Screenshot: screenshot mode", HOTKEY_DEFAULT = "Ctrl+Alt+S";

    static final String HOTKEY_KEY = "hotkey";

    private MontoyaApi api;
    private Menu menu;
    private Registration hotkeyReg;
    private volatile String hotkey = HOTKEY_DEFAULT;
    private volatile Profiles profiles = new Profiles();

    @Override
    public void initialize(MontoyaApi api) {
        this.api = api;
        api.extension().setName("Burp Screenshot");
        var prefs = api.persistence().preferences();
        profiles = Profiles.load(prefs.getString(KEY), prefs.getString(LEGACY_KEY));
        if (prefs.getString(KEY) == null) persist(); // migration written once
        menu = new Menu(this);
        api.userInterface().registerContextMenuItemsProvider(menu);
        // Hotkey for the screenshot mode window: stored here, editable in the Burp Screenshot tab (also listed in Burp > Settings > Hotkeys)
        String saved = prefs.getString(HOTKEY_KEY);
        String err = setHotkey(saved != null && !saved.isBlank() ? saved : HOTKEY_DEFAULT);
        if (err != null) api.logging().logToError("Burp Screenshot: hotkey not registered: " + err);
        api.userInterface().registerSuiteTab("Burp Screenshot", new SettingsPanel(this)); // after the hotkey: the tab shows it
        api.extension().registerUnloadingHandler(this::unload);
        api.logging().logToOutput("Burp Screenshot loaded. Active profile: " + profiles.activeName() + ". Hotkey " + hotkey + " opens the screenshot mode");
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

    String hotkey() { return hotkey; }

    /** Binds the screenshot mode hotkey ("Ctrl+Alt+S" style) and saves it; null when done, else why it failed (the previous one stays). */
    synchronized String setHotkey(String combo) {
        Registration old = hotkeyReg;
        String prev = hotkey;
        if (old != null) old.deregister();
        try {
            hotkeyReg = api.userInterface().registerHotKeyHandler(HotKey.hotKey(HOTKEY_NAME, combo), menu::screenshotMode);
        } catch (RuntimeException ex) {
            if (old != null) hotkeyReg = api.userInterface().registerHotKeyHandler(HotKey.hotKey(HOTKEY_NAME, prev), menu::screenshotMode);
            return String.valueOf(ex.getMessage());
        }
        hotkey = combo;
        api.persistence().preferences().setString(HOTKEY_KEY, combo);
        return null;
    }

    Profiles profiles() { return profiles; }

    /** Settings of the active profile (also used by the quick action). */
    Settings settings() { return profiles.active(); }

    /** Persists all profiles (also called after the figure counter changed). */
    synchronized void persist() {
        api.persistence().preferences().setString(KEY, profiles.toJson());
    }
}
