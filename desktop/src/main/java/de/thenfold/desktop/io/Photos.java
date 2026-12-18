package de.thenfold.desktop.io;

import org.w3c.dom.NodeList;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.plugins.tiff.BaselineTIFFTagSet;
import javax.imageio.plugins.tiff.TIFFTag;
import javax.imageio.stream.ImageInputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Iterator;

public final class Photos {
    private static final String JPEG_METADATA = "javax_imageio_jpeg_image_1.0";

    private Photos() { }

    /** Read a bounded preview, even for a very large camera image or a photo without a file extension. */
    public static BufferedImage read(Path file, int width, int height) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(file.toFile())) {
            if (input == null) {
                throw new IOException("Cannot open the image.");
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new IOException("Unsupported image format.");
            }
            ImageReader reader = readers.next();
            try {
                boolean jpeg = "JPEG".equalsIgnoreCase(reader.getFormatName());
                reader.setInput(input, true, !jpeg);
                int orientation = jpeg ? jpegOrientation(reader) : 1;
                // Subsample in the camera's coordinate system before rotating the preview.
                int maxWidth = orientation >= 5 ? height : width;
                int maxHeight = orientation >= 5 ? width : height;
                int step = Math.max(1, Math.max(reader.getWidth(0) / maxWidth, reader.getHeight(0) / maxHeight));
                ImageReadParam param = reader.getDefaultReadParam();
                param.setSourceSubsampling(step, step, 0, 0);
                return fit(reader.read(0, param), maxWidth, maxHeight, orientation);
            } finally {
                reader.dispose();
            }
        }
    }

    private static int jpegOrientation(ImageReader reader) {
        try {
            IIOMetadata metadata = reader.getImageMetadata(0);
            if (metadata == null || !JPEG_METADATA.equals(metadata.getNativeMetadataFormatName())) {
                return 1;
            }
            IIOMetadataNode root = (IIOMetadataNode) metadata.getAsTree(JPEG_METADATA);
            // ImageIO exposes JPEG APP1 segments (marker 225), including EXIF, as unknown markers.
            NodeList markers = root.getElementsByTagName("unknown");
            for (int i = 0; i < markers.getLength(); i++) {
                IIOMetadataNode marker = (IIOMetadataNode) markers.item(i);
                if (!"225".equals(marker.getAttribute("MarkerTag")) || !(marker.getUserObject() instanceof byte[])) {
                    continue;
                }
                byte[] data = (byte[]) marker.getUserObject();
                if (data.length >= 14 && "Exif\0\0".equals(new String(data, 0, 6, StandardCharsets.US_ASCII))) {
                    return exifOrientation(ByteBuffer.wrap(data, 6, data.length - 6).slice());
                }
            }
        } catch (IOException invalid) {
            // Unreadable metadata should not prevent decoding the photo.
        }
        return 1;
    }

    /** Read only the single SHORT orientation tag in the first TIFF directory. */
    private static int exifOrientation(ByteBuffer tiff) {
        short order = tiff.getShort();
        if (order == 0x4949) {
            tiff.order(ByteOrder.LITTLE_ENDIAN);
        } else if (order != 0x4d4d) {
            return 1;
        }
        if (tiff.getShort() != 42) {
            return 1;
        }
        int offset = tiff.getInt();
        if (offset < 8 || offset > tiff.limit() - 2) {
            return 1;
        }
        int count = Short.toUnsignedInt(tiff.getShort(offset));
        int entry = offset + 2;
        for (int i = 0; i < count && entry <= tiff.limit() - 12; i++, entry += 12) {
            if (tiff.getShort(entry) == BaselineTIFFTagSet.TAG_ORIENTATION
                    && tiff.getShort(entry + 2) == TIFFTag.TIFF_SHORT && tiff.getInt(entry + 4) == 1) {
                int value = tiff.getShort(entry + 8);
                return value >= 1 && value <= 8 ? value : 1;
            }
        }
        return 1;
    }

    public static BufferedImage fit(BufferedImage image, int width, int height) {
        return fit(image, width, height, 1);
    }

    private static BufferedImage fit(BufferedImage image, int width, int height, int orientation) {
        double scale = Math.min(1, Math.min((double) width / image.getWidth(), (double) height / image.getHeight()));
        if (scale == 1 && orientation == 1) {
            return image;
        }
        int w = Math.max(1, (int) Math.round(image.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(image.getHeight() * scale));
        boolean swap = orientation >= 5;
        BufferedImage result = new BufferedImage(swap ? h : w, swap ? w : h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = result.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            orient(g, orientation, w, h);
            g.drawImage(image, 0, 0, w, h, null);
        } finally {
            g.dispose();
        }
        return result;
    }

    private static void orient(Graphics2D g, int orientation, int w, int h) {
        switch (orientation) {
            case 2: g.translate(w, 0); g.scale(-1, 1); break;
            case 3: g.translate(w, h); g.rotate(Math.PI); break;
            case 4: g.translate(0, h); g.scale(1, -1); break;
            case 5: g.rotate(Math.PI / 2); g.scale(1, -1); break;
            case 6: g.translate(h, 0); g.rotate(Math.PI / 2); break;
            case 7: g.translate(h, w); g.rotate(Math.PI / 2); g.scale(-1, 1); break;
            case 8: g.translate(0, w); g.rotate(-Math.PI / 2); break;
        }
    }
}
