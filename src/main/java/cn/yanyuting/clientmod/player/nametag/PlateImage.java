package cn.yanyuting.clientmod.player.nametag;

import org.w3c.dom.*;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.List;

import javax.imageio.*;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** Decode a bounded PNG or animated GIF, compositing partial frames and disposal operations. */
final class PlateImage {
    // 允许 4K 背景和 280x236、137 帧的悬停 GIF. 单文件解码上限独立于纹理缓存预算.
    static final int MAX_WIDTH = 4096, MAX_HEIGHT = 4096, MAX_PIXELS = 10 * 1024 * 1024;
    static final int MAX_FRAMES = 160;
    final List<BufferedImage> frames = new ArrayList<>();
    final List<Integer> ends = new ArrayList<>();
    int duration, pixels;

    private static Node child(Node node, String key) {
        if (node != null)
            for (Node c = node.getFirstChild(); c != null; c = c.getNextSibling())
                if (key.equals(c.getNodeName())) return c;
        return null;
    }

    private static String attr(Node n, String name, String def) {
        if (n == null || n.getAttributes().getNamedItem(name) == null) return def;
        return n.getAttributes().getNamedItem(name).getNodeValue();
    }

    private static int num(Node n, String name, int def) {
        return Integer.parseInt(attr(n, name, "" + def));
    }

    static PlateImage read(byte[] bytes) throws IOException {
        try (MemoryCacheImageInputStream in =
                new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) throw new IOException("Invalid image");
            ImageReader r = readers.next();
            try {
                r.setInput(in);
                boolean gif = "gif".equalsIgnoreCase(r.getFormatName());
                if (!gif && !"png".equalsIgnoreCase(r.getFormatName()))
                    throw new IOException("Only GIF/PNG");
                int w = r.getWidth(0), h = r.getHeight(0);
                if (gif) {
                    Node screen =
                            child(
                                    r.getStreamMetadata().getAsTree("javax_imageio_gif_stream_1.0"),
                                    "LogicalScreenDescriptor");
                    w = num(screen, "logicalScreenWidth", w);
                    h = num(screen, "logicalScreenHeight", h);
                }
                if (w <= 0 || h <= 0 || w > MAX_WIDTH || h > MAX_HEIGHT)
                    throw new IOException("Invalid image size");
                PlateImage result = new PlateImage();
                int count = gif ? r.getNumImages(true) : 1;
                if (count < 1 || count > MAX_FRAMES || (long) w * h * count > MAX_PIXELS)
                    throw new IOException("Too many frame pixels");
                BufferedImage canvas = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                for (int i = 0; i < count; i++) {
                    if (r.getWidth(i) > w || r.getHeight(i) > h)
                        throw new IOException("Oversize frame");
                    Node meta =
                            gif
                                    ? r.getImageMetadata(i).getAsTree("javax_imageio_gif_image_1.0")
                                    : null;
                    Node desc = child(meta, "ImageDescriptor"),
                            control = child(meta, "GraphicControlExtension");
                    int x = num(desc, "imageLeftPosition", 0), y = num(desc, "imageTopPosition", 0);
                    BufferedImage image = r.read(i),
                            frame = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                    Graphics2D g = frame.createGraphics();
                    g.drawImage(canvas, 0, 0, null);
                    g.drawImage(image, x, y, null);
                    g.dispose();
                    result.frames.add(frame);
                    result.pixels += w * h;
                    result.duration += Math.max(2, num(control, "delayTime", 10)) * 10;
                    result.ends.add(result.duration);
                    String disposal = attr(control, "disposalMethod", "");
                    if (!"restoreToPrevious".equals(disposal)) {
                        Graphics2D next = canvas.createGraphics();
                        next.setComposite(AlphaComposite.Src);
                        next.drawImage(frame, 0, 0, null);
                        if ("restoreToBackgroundColor".equals(disposal)) {
                            next.setComposite(AlphaComposite.Clear);
                            next.fillRect(x, y, image.getWidth(), image.getHeight());
                        }
                        next.dispose();
                    }
                }
                return result;
            } finally {
                r.dispose();
            }
        }
    }

    int index(long time) {
        int pos = (int) Math.floorMod(time, (long) duration), i = 0;
        while (pos >= ends.get(i)) i++;
        return i;
    }
}
