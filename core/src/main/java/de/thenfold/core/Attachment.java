package de.thenfold.core;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/** A version owns the display name. Only a verified content key is ever used as a path. */
public final class Attachment {
    static final Pattern FILE_NAME = Pattern.compile("[0-9a-f]{64}" + Pattern.quote(TextFile.SUFFIX));
    private static final int MAX_NAME_LENGTH = 255;
    private final String name;
    private final String fileName;

    Attachment(String name, String fileName) throws Journal.InvalidRecordException {
        if (!FILE_NAME.matcher(fileName).matches() || name == null || name.length() > MAX_NAME_LENGTH
                || !name.toLowerCase(Locale.ROOT).endsWith(TextFile.SUFFIX)
                || name.codePoints().anyMatch(c -> c == '/' || c == '\\' || Character.isISOControl(c)
                        || Character.getType(c) == Character.SURROGATE || c == 0x2028 || c == 0x2029
                        || Journal.isBidiControl(c))) {
            throw new Journal.InvalidRecordException("Invalid TXT attachment name or key.");
        }
        this.name = name;
        this.fileName = fileName;
    }

    public String name() {
        return name;
    }

    String fileName() {
        return fileName;
    }

    static Attachment read(DataInputStream input) throws IOException {
        return new Attachment(readField(input), readField(input));
    }

    private static String readField(DataInputStream input) throws IOException {
        int length = input.readUnsignedShort();
        if (length > MAX_NAME_LENGTH * 3) {
            throw new Journal.InvalidRecordException("Attachment metadata is too long.");
        }
        byte[] bytes = new byte[length];
        input.readFully(bytes);
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
    }

    void write(DataOutputStream output) throws IOException {
        for (String field : new String[] {name, fileName}) {
            byte[] bytes = field.getBytes(StandardCharsets.UTF_8);
            output.writeShort(bytes.length);
            output.write(bytes);
        }
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof Attachment)) {
            return false;
        }
        Attachment that = (Attachment) other;
        return name.equals(that.name) && fileName.equals(that.fileName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, fileName);
    }
}
