package org.aastrika.util;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.imageio.ImageIO;

import com.github.weisj.jsvg.SVGDocument;
import com.github.weisj.jsvg.geometry.size.FloatSize;
import com.github.weisj.jsvg.parser.LoaderContext;
import com.github.weisj.jsvg.parser.ResourceLoader;
import com.github.weisj.jsvg.parser.SVGLoader;
import com.github.weisj.jsvg.parser.SynchronousResourceLoader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Renders an SVG to a small PNG (registry certificate thumbnails) with JSVG. Only embedded
 * {@code data:} images are loaded — any http/file reference in a template is refused, so rendering
 * never makes a network or file request.
 */
@Component
public class SvgThumbnailRenderer {

    private static final Pattern TEXT = Pattern.compile("<text\\b([^>]*)>(.*?)</text>", Pattern.DOTALL);
    private static final Pattern TSPAN_ANCHOR = Pattern.compile("<tspan\\b[^>]*\\btext-anchor=\"([^\"]+)\"");

    private final int width;

    public SvgThumbnailRenderer(@Value("${registry-certificate.thumbnail-width:400}") int width) {
        this.width = width;
    }

    public byte[] toPng(String svg) {
        ResourceLoader inner = new SynchronousResourceLoader();
        ResourceLoader dataOnly = uri -> {
            if (!"data".equalsIgnoreCase(uri.getScheme())) {
                throw new IOException("external image refused");
            }
            return inner.loadImage(uri);
        };
        SVGDocument doc = new SVGLoader().load(
                new ByteArrayInputStream(liftTextAnchor(svg).getBytes(StandardCharsets.UTF_8)), null,
                LoaderContext.builder().resourceLoader(dataOnly).build());
        if (doc == null) {
            throw new IllegalStateException("SVG could not be parsed");
        }
        FloatSize size = doc.size();
        int height = Math.max(1, Math.round(width * size.height / size.width));
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, width, height);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.scale(width / size.width, height / size.height);
            doc.render(null, g);
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, "png", out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    /**
     * JSVG 1.6 ignores text-anchor on {@code <tspan>}; the registry templates centre their text that way,
     * so the anchor is copied onto the parent {@code <text>} (when it has none) before rendering. Only the
     * copy being rendered changes, never the stored SVG.
     */
    static String liftTextAnchor(String svg) {
        Matcher m = TEXT.matcher(svg);
        StringBuilder out = new StringBuilder(svg.length() + 64);
        while (m.find()) {
            String attrs = m.group(1);
            Matcher anchor = TSPAN_ANCHOR.matcher(m.group(2));
            String replacement = !attrs.contains("text-anchor") && anchor.find()
                    ? "<text text-anchor=\"" + anchor.group(1) + "\"" + attrs + ">" + m.group(2) + "</text>"
                    : m.group(0);
            m.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(out);
        return out.toString();
    }
}
