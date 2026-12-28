package com.kfmdmsolutions.ivelt;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.webkit.WebResourceResponse;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;
import androidx.webkit.WebViewAssetLoader;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

/**
 * The "Font" setting: the phone's font, the old Android font, or a font file the user picked.
 *
 * The forum asks for Verdana, Arial etc., which Android replaces with the phone's own font. The style
 * sheet made here gives those names our font instead, so icons and code keep their own fonts.
 */
public class ForumFont implements WebViewAssetLoader.PathHandler {
    public static final String KEY = "forum_font";
    public static final String PHONE = "phone";
    public static final String OLD = "old";
    public static final String CUSTOM = "custom";

    /** Where the app serves the style sheet and the user's font file from. */
    public static final String PATH = "/kfmdm/font/";

    private static final String CUSTOM_NAME = "forum_font_name";
    private static final String CUSTOM_VERSION = "forum_font_version";
    private static final int MAX_SIZE = 20 * 1024 * 1024;
    private static final String[] FORUM_FONTS = {"Verdana", "Arial", "Helvetica", "Helvetica Neue",
            "Trebuchet MS", "Lucida Grande", "Open Sans", "Droid Sans"};

    private final Context context;

    ForumFont(Context context) {
        this.context = context.getApplicationContext();
    }

    private SharedPreferences preferences() {
        return PreferenceManager.getDefaultSharedPreferences(context);
    }

    private File customFile() {
        return new File(context.getFilesDir(), "forum_font");
    }

    /** The font in use. Falls back to the phone's font if the user's font file is gone. */
    String getChoice() {
        String choice = preferences().getString(KEY, PHONE);
        return CUSTOM.equals(choice) && !customFile().exists() ? PHONE : choice;
    }

    String getCustomName() {
        return preferences().getString(CUSTOM_NAME, "");
    }

    /** The style sheet's address, or an empty string for the phone's font. It changes with the font. */
    String getStyleSheetUrl() {
        switch (getChoice()) {
            case OLD:
                return PATH + "old.css";
            case CUSTOM:
                return PATH + "custom.css?v=" + preferences().getLong(CUSTOM_VERSION, 0);
            default:
                return "";
        }
    }

    @Nullable
    @Override
    public WebResourceResponse handle(@NonNull String path) {
        try {
            switch (path) {
                case "old.css":
                    // Hebrew letters only: that's all this font has
                    String hebrew = "unicode-range:U+0590-05FF,U+FB1D-FB4F;";
                    return css(fontFace("400", "/kfmdm/assets/fonts/NotoSansHebrew-Regular.ttf", hebrew)
                            + fontFace("700", "/kfmdm/assets/fonts/NotoSansHebrew-Bold.ttf", hebrew));
                case "custom.css":
                    // Letters the font doesn't have still show in the phone's font
                    return css(fontFace(isVariable(customFile()) ? "100 900" : "400",
                            PATH + "custom?v=" + preferences().getLong(CUSTOM_VERSION, 0), ""));
                case "custom":
                    return new WebResourceResponse("font/ttf", null, new FileInputStream(customFile()));
            }
        } catch (IOException e) {
            android.util.Log.d("ForumFont", "Can't load " + path, e);
        }
        return null;
    }

    private static WebResourceResponse css(String css) {
        return new WebResourceResponse("text/css", "utf-8",
                new ByteArrayInputStream(css.getBytes(StandardCharsets.UTF_8)));
    }

    private static String fontFace(String weight, String url, String extra) {
        StringBuilder css = new StringBuilder();
        for (String name : FORUM_FONTS) {
            css.append("@font-face{font-family:\"").append(name).append("\";font-weight:").append(weight)
                    .append(";src:url(\"").append(url).append("\");").append(extra).append("}\n");
        }
        return css.toString();
    }

    /** Copies the picked file into the app and starts using it. Throws if it isn't a font. */
    void importCustom(Uri uri) throws IOException {
        File temp = new File(context.getFilesDir(), "forum_font.tmp");
        try {
            try (InputStream in = context.getContentResolver().openInputStream(uri);
                 OutputStream out = new FileOutputStream(temp)) {
                if (in == null) throw new IOException("Can't open the file");
                byte[] buffer = new byte[16384];
                int total = 0;
                for (int read; (read = in.read(buffer)) != -1; ) {
                    total += read;
                    if (total > MAX_SIZE) throw new IOException("The file is too big");
                    out.write(buffer, 0, read);
                }
            }
            if (!isFont(temp)) throw new IOException("Not a font file");
            if (!temp.renameTo(customFile())) throw new IOException("Can't save the font");
        } finally {
            temp.delete();
        }
        preferences().edit()
                .putString(KEY, CUSTOM)
                .putString(CUSTOM_NAME, getFileName(uri))
                .putLong(CUSTOM_VERSION, System.currentTimeMillis())
                .apply();
    }

    private String getFileName(Uri uri) {
        String name = null;
        try (Cursor cursor = context.getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) name = cursor.getString(0);
        } catch (RuntimeException e) {
            android.util.Log.d("ForumFont", "Can't read the file name", e);
        }
        return name == null ? "" : name.replaceFirst("\\.[^.]*$", "");
    }

    private static boolean isFont(File file) throws IOException {
        try (RandomAccessFile font = new RandomAccessFile(file, "r")) {
            if (font.length() < 12) return false;
            switch (font.readInt()) {
                case 0x00010000: // TrueType
                case 0x74727565: // "true"
                case 0x4F54544F: // "OTTO", OpenType
                case 0x774F4646: // "wOFF"
                case 0x774F4632: // "wOF2"
                    return true;
                default:
                    return false;
            }
        }
    }

    /** Whether one file holds all the weights. If not, the WebView makes the bold letters itself. */
    private static boolean isVariable(File file) throws IOException {
        try (RandomAccessFile font = new RandomAccessFile(file, "r")) {
            int type = font.readInt();
            if (type != 0x00010000 && type != 0x74727565 && type != 0x4F54544F) return false;
            int tables = font.readUnsignedShort();
            for (int i = 0; i < tables; i++) {
                font.seek(12 + 16L * i);
                if (font.readInt() == 0x66766172) return true; // "fvar"
            }
            return false;
        }
    }
}
