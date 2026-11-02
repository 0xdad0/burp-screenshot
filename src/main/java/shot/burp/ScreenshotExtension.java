package shot.burp;

import burp.api.montoya.BurpExtension;
import burp.api.montoya.MontoyaApi;
import shot.core.Profiles;
import shot.core.Settings;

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
        api.logging().logToOutput("Burp Screenshot loaded. Active profile: " + profiles.activeName());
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
