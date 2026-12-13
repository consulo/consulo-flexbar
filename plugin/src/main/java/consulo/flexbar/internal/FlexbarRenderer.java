/*
 * Copyright 2013-2026 consulo.io
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package consulo.flexbar.internal;

import consulo.ui.ex.awtUnsafe.TargetAWT;
import consulo.ui.image.IconLibraryManager;
import consulo.ui.image.Image;
import consulo.ui.image.ImageEffects;
import org.jspecify.annotations.Nullable;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * Draws one Flexbar key (60px high) as a PNG data URL.
 *
 * @author VISTALL
 * @since 2026-12-13
 */
final class FlexbarRenderer {
    static final int HEIGHT = 60;

    private static final int MIN_WIDTH = 140;
    private static final int MAX_WIDTH = 480;
    // 16px icons scaled up to nearly the full 60px key height
    private static final int ICON_SIZE = 44;
    private static final int PADDING = 28;
    private static final int GAP = 8;
    private static final int ARC = 14;
    private static final int STRIP_GAP = 10;

    private static final Color BACKGROUND = new Color(0x3C3F41);
    private static final Color BACKGROUND_ACCENT = new Color(0x3574F0);
    private static final Color PRESSED_OVERLAY = new Color(255, 255, 255, 70);
    private static final Color TEXT = new Color(0xEDEDED);
    private static final Color TEXT_DISABLED = new Color(0x7A7E85);
    private static final int FONT_SIZE = 30;
    // the bundled semi-bold face (the same FlatLaf uses); java has no semi-bold style of its own
    private static final String SEMIBOLD_FAMILY = "Inter SemiBold";

    /**
     * @param enabled          draws the text greyed out when {@code false}
     * @param needDisabledIcon the icon is the enabled one and has to be greyed out here
     * @param fixedWidth       width of the slot on the bar, or {@code 0} to size the key to its content
     */
    static BufferedImage renderImage(@Nullable Image icon,
                                     @Nullable String text,
                                     boolean enabled,
                                     boolean needDisabledIcon,
                                     boolean accent,
                                     int fixedWidth) {
        String label = text == null || text.isBlank() ? null : text;

        BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        Graphics2D probeGraphics = probe.createGraphics();
        FontMetrics metrics = probeGraphics.getFontMetrics(FontHolder.FONT);
        probeGraphics.dispose();

        int contentWidth = 0;
        if (icon != null) {
            contentWidth += ICON_SIZE;
        }
        if (label != null) {
            if (icon != null) {
                contentWidth += GAP;
            }
            contentWidth += metrics.stringWidth(label);
        }

        int width = fixedWidth > 0 ? fixedWidth : Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, contentWidth + PADDING * 2));

        BufferedImage image = new BufferedImage(width, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);

            g.setColor(accent ? BACKGROUND_ACCENT : BACKGROUND);
            g.fill(new RoundRectangle2D.Float(2, 2, width - 4, HEIGHT - 4, ARC, ARC));

            int x = Math.max(PADDING, (width - contentWidth) / 2);
            if (icon != null) {
                // as TBItemButton: the dark variant first, then the disabled look
                Image darkIcon = toDarkVariant(icon);
                paintIcon(g, needDisabledIcon ? ImageEffects.grayed(darkIcon) : darkIcon, x, (HEIGHT - ICON_SIZE) / 2);
                x += ICON_SIZE + GAP;
            }

            if (label != null) {
                g.setFont(FontHolder.FONT);
                g.setColor(enabled ? TEXT : TEXT_DISABLED);
                int maxTextWidth = width - x - PADDING;
                String fitted = fit(label, metrics, maxTextWidth);
                g.drawString(fitted, x, (HEIGHT - metrics.getHeight()) / 2 + metrics.getAscent());
            }
        }
        finally {
            g.dispose();
        }

        return image;
    }

    /**
     * Lays the keys out left to right on a black strip of the given width; keys that do not fit are dropped.
     *
     * @return x of every key that fits, in order
     */
    /**
     * The key flattened onto the black strip background, as Direct Draw shows it.
     */
    static BufferedImage onStrip(BufferedImage key) {
        BufferedImage result = new BufferedImage(key.getWidth(), HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = result.createGraphics();
        try {
            g.setColor(Color.BLACK);
            g.fillRect(0, 0, key.getWidth(), HEIGHT);
            g.drawImage(key, 0, 0, null);
        }
        finally {
            g.dispose();
        }
        return result;
    }

    /**
     * The key while a finger is on it: lightened, on the strip background.
     */
    static BufferedImage pressed(BufferedImage key) {
        BufferedImage result = onStrip(key);
        Graphics2D g = result.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(PRESSED_OVERLAY);
            g.fill(new RoundRectangle2D.Float(2, 2, key.getWidth() - 4, HEIGHT - 4, ARC, ARC));
        }
        finally {
            g.dispose();
        }
        return result;
    }

    static List<Integer> layoutStrip(List<BufferedImage> keys, int stripWidth) {
        List<Integer> xs = new ArrayList<>();
        int x = 0;
        for (BufferedImage key : keys) {
            if (x + key.getWidth() > stripWidth) {
                break;
            }
            xs.add(x);
            x += key.getWidth() + STRIP_GAP;
        }
        return xs;
    }

    static BufferedImage paintStrip(List<BufferedImage> keys, List<Integer> xs, int stripWidth) {
        BufferedImage strip = new BufferedImage(stripWidth, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = strip.createGraphics();
        try {
            g.setColor(Color.BLACK);
            g.fillRect(0, 0, stripWidth, HEIGHT);
            for (int i = 0; i < xs.size(); i++) {
                g.drawImage(keys.get(i), xs.get(i), 0, null);
            }
        }
        finally {
            g.dispose();
        }
        return strip;
    }

    private static String fit(String text, FontMetrics metrics, int maxWidth) {
        if (metrics.stringWidth(text) <= maxWidth) {
            return text;
        }

        String ellipsis = "…";
        for (int end = text.length() - 1; end > 0; end--) {
            String candidate = text.substring(0, end) + ellipsis;
            if (metrics.stringWidth(candidate) <= maxWidth) {
                return candidate;
            }
        }
        return ellipsis;
    }

    /**
     * The bar is always dark: with a light icon theme use the inverted icon, as the mac touch bar does.
     */
    private static Image toDarkVariant(Image icon) {
        IconLibraryManager iconLibraryManager = IconLibraryManager.get();
        if (iconLibraryManager.getActiveLibrary().isDark()) {
            return icon;
        }
        return iconLibraryManager.inverseIcon(icon);
    }

    /**
     * Scales while painting: {@link ImageEffects#resize} does not scale layered icons (a run configuration with its
     * "running" badge), they would be painted at 16px. Vector icons stay sharp under the transform.
     */
    private static void paintIcon(Graphics2D g, Image icon, int x, int y) {
        Icon awtIcon = TargetAWT.to(icon);
        int width = Math.max(1, awtIcon.getIconWidth());
        int height = Math.max(1, awtIcon.getIconHeight());
        double scale = Math.min((double) ICON_SIZE / width, (double) ICON_SIZE / height);

        Graphics2D iconGraphics = (Graphics2D) g.create();
        try {
            iconGraphics.translate(x + (ICON_SIZE - width * scale) / 2, y + (ICON_SIZE - height * scale) / 2);
            iconGraphics.scale(scale, scale);
            awtIcon.paintIcon(null, iconGraphics, 0, 0);
        }
        finally {
            iconGraphics.dispose();
        }
    }

    static String toDataUrl(BufferedImage image) {
        try {
            ByteArrayOutputStream stream = new ByteArrayOutputStream();
            ImageIO.write(image, "png", stream);
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(stream.toByteArray());
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private FlexbarRenderer() {
    }

    /**
     * Created on first use - the bundled fonts are registered during startup.
     */
    private static final class FontHolder {
        static final Font FONT = createFont();

        private static Font createFont() {
            Font semiBold = new Font(SEMIBOLD_FAMILY, Font.PLAIN, FONT_SIZE);
            if (SEMIBOLD_FAMILY.equals(semiBold.getFamily())) {
                return semiBold;
            }
            return new Font(Font.SANS_SERIF, Font.BOLD, FONT_SIZE);
        }
    }
}
