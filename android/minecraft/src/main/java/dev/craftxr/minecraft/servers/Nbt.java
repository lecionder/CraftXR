package dev.craftxr.minecraft.servers;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal reader/writer for Minecraft's NBT format (uncompressed, as in servers.dat). Every tag type is read and
 * written back unchanged, so fields CraftXR does not know survive an edit.
 */
public final class Nbt {
    public static final byte END = 0, BYTE = 1, SHORT = 2, INT = 3, LONG = 4, FLOAT = 5, DOUBLE = 6, BYTE_ARRAY = 7,
            STRING = 8, LIST = 9, COMPOUND = 10, INT_ARRAY = 11, LONG_ARRAY = 12;
    private static final int MAX_DEPTH = 64;
    private static final int MAX_LENGTH = 1 << 24;

    private Nbt() {}

    /** A tag: {@code value} is a Byte/Short/Integer/Long/Float/Double/byte[]/String/int[]/long[], a {@link Compound} or a {@link ListTag}. */
    public static final class Tag {
        public final byte type;
        public final Object value;

        public Tag(byte type, Object value) {
            this.type = type;
            this.value = value;
        }

        public static Tag string(String s) { return new Tag(STRING, s); }
    }

    /** Named tags in file order. */
    public static final class Compound {
        public final Map<String, Tag> tags = new LinkedHashMap<>();

        public String getString(String name) {
            Tag t = tags.get(name);
            return t != null && t.type == STRING ? (String) t.value : null;
        }

        public void putString(String name, String value) {
            if (value == null) tags.remove(name);
            else tags.put(name, Tag.string(value));
        }

        public ListTag getList(String name) {
            Tag t = tags.get(name);
            return t != null && t.type == LIST ? (ListTag) t.value : null;
        }
    }

    public static final class ListTag {
        public byte elementType;
        public final List<Object> items = new ArrayList<>();

        public ListTag(byte elementType) {
            this.elementType = elementType;
        }
    }

    /** Reads the root tag (a named compound; the name is ignored). */
    public static Compound readRoot(DataInput in) throws IOException {
        byte type = in.readByte();
        if (type != COMPOUND) throw new IOException("NBT root is not a compound (type " + type + ")");
        in.readUTF();
        return (Compound) readPayload(in, COMPOUND, 0);
    }

    public static void writeRoot(DataOutput out, Compound root) throws IOException {
        out.writeByte(COMPOUND);
        out.writeUTF("");
        writePayload(out, COMPOUND, root);
    }

    private static Object readPayload(DataInput in, byte type, int depth) throws IOException {
        if (depth > MAX_DEPTH) throw new IOException("NBT nested too deeply");
        switch (type) {
            case BYTE: return in.readByte();
            case SHORT: return in.readShort();
            case INT: return in.readInt();
            case LONG: return in.readLong();
            case FLOAT: return in.readFloat();
            case DOUBLE: return in.readDouble();
            case BYTE_ARRAY: {
                byte[] b = new byte[length(in)];
                in.readFully(b);
                return b;
            }
            case STRING: return in.readUTF();
            case LIST: {
                byte el = in.readByte();
                int n = length(in);
                ListTag l = new ListTag(el);
                for (int i = 0; i < n; i++) l.items.add(readPayload(in, el, depth + 1));
                return l;
            }
            case COMPOUND: {
                Compound c = new Compound();
                while (true) {
                    byte t = in.readByte();
                    if (t == END) return c;
                    String name = in.readUTF();
                    c.tags.put(name, new Tag(t, readPayload(in, t, depth + 1)));
                }
            }
            case INT_ARRAY: {
                int[] a = new int[length(in)];
                for (int i = 0; i < a.length; i++) a[i] = in.readInt();
                return a;
            }
            case LONG_ARRAY: {
                long[] a = new long[length(in)];
                for (int i = 0; i < a.length; i++) a[i] = in.readLong();
                return a;
            }
            default: throw new IOException("Unknown NBT tag type " + type);
        }
    }

    private static int length(DataInput in) throws IOException {
        int n = in.readInt();
        if (n < 0 || n > MAX_LENGTH) throw new IOException("Bad NBT length " + n);
        return n;
    }

    private static void writePayload(DataOutput out, byte type, Object v) throws IOException {
        switch (type) {
            case BYTE: out.writeByte((Byte) v); break;
            case SHORT: out.writeShort((Short) v); break;
            case INT: out.writeInt((Integer) v); break;
            case LONG: out.writeLong((Long) v); break;
            case FLOAT: out.writeFloat((Float) v); break;
            case DOUBLE: out.writeDouble((Double) v); break;
            case BYTE_ARRAY: {
                byte[] b = (byte[]) v;
                out.writeInt(b.length);
                out.write(b);
                break;
            }
            case STRING: out.writeUTF((String) v); break;
            case LIST: {
                ListTag l = (ListTag) v;
                out.writeByte(l.items.isEmpty() ? (l.elementType == END ? END : l.elementType) : l.elementType);
                out.writeInt(l.items.size());
                for (Object o : l.items) writePayload(out, l.elementType, o);
                break;
            }
            case COMPOUND: {
                for (Map.Entry<String, Tag> e : ((Compound) v).tags.entrySet()) {
                    out.writeByte(e.getValue().type);
                    out.writeUTF(e.getKey());
                    writePayload(out, e.getValue().type, e.getValue().value);
                }
                out.writeByte(END);
                break;
            }
            case INT_ARRAY: {
                int[] a = (int[]) v;
                out.writeInt(a.length);
                for (int x : a) out.writeInt(x);
                break;
            }
            case LONG_ARRAY: {
                long[] a = (long[]) v;
                out.writeInt(a.length);
                for (long x : a) out.writeLong(x);
                break;
            }
            default: throw new IOException("Unknown NBT tag type " + type);
        }
    }
}
