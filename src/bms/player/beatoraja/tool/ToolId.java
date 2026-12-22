package bms.player.beatoraja.tool;

import java.util.regex.Pattern;

/** The form of an external tool's id. An id is also its directory name. */
public final class ToolId {
    private static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9._-]{0,63}");

    private ToolId() {}

    public static boolean isValid(String id) {
        return id != null && ID.matcher(id).matches();
    }
}
