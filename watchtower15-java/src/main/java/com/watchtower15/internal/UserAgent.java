package com.watchtower15.internal;

import com.watchtower15.SdkInfo;
import com.watchtower15.errors.ConfigurationException;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * The <code>User-Agent</code> of every request: <code>
 * watchtower15-java/&lt;version&gt; java/&lt;feature&gt;[ &lt;framework&gt;/&lt;version&gt;][ &lt;appInfo&gt;]
 * </code>.
 */
public final class UserAgent {
    private static final Pattern UNSAFE = Pattern.compile("[^0-9A-Za-z.+-]");
    private static final Pattern FRAMEWORK_NAME = Pattern.compile("[a-z0-9-]+");
    private static final Pattern FRAMEWORK_VERSION = Pattern.compile("[0-9A-Za-z.+-]+");
    private static final Pattern APP_INFO = Pattern.compile("[A-Za-z0-9._-]+/[A-Za-z0-9._+-]+");
    private static final int VERSION_MAX = 46;

    private UserAgent() {}

    /** Checks a framework's name and version. */
    public static String framework(String name, String version) {
        if (!FRAMEWORK_NAME.matcher(name).matches()
                || !FRAMEWORK_VERSION.matcher(version).matches()) {
            throw new ConfigurationException(
                    "the framework name must be lower-case letters, digits and - and its version letters, digits and .+-");
        }
        return name + "/" + version;
    }

    /** Checks an appInfo: <code>name/version</code>, letters, digits and <code>._+-</code> only. */
    public static String appInfo(String value) {
        if (!APP_INFO.matcher(value).matches()) {
            throw new ConfigurationException(
                    "appInfo must look like name/version, with letters, digits and ._+- only");
        }
        return value;
    }

    /** The header for a version, a framework (already checked) and an appInfo (already checked). */
    public static String build(
            String version, @Nullable String framework, @Nullable String appInfo) {
        String raw = version.startsWith("v") ? version.substring(1) : version;
        String safe = UNSAFE.matcher(raw).replaceAll("-");
        if (safe.length() > VERSION_MAX) {
            safe = safe.substring(0, VERSION_MAX);
        }
        if (safe.isEmpty()) {
            safe = "dev";
        }
        StringBuilder out =
                new StringBuilder("watchtower15-java/")
                        .append(safe)
                        .append(" java/")
                        .append(Runtime.version().feature());
        if (framework != null) {
            out.append(' ').append(framework);
        }
        if (appInfo != null) {
            out.append(' ').append(appInfo);
        }
        return out.toString();
    }

    /** The header for this build of the SDK. */
    public static String build(@Nullable String framework, @Nullable String appInfo) {
        return build(SdkInfo.VERSION, framework, appInfo);
    }
}
