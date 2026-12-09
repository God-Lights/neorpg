package com.officialgl.neorpg.core.net;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Turns messages into bytes and back. Each message starts with its own name, so adding a message
 * later does not renumber the others. Reading is strict: sizes are checked before anything is
 * allocated, and anything unexpected is a {@link BadMessage}, never another exception.
 */
public final class Codec<M> {
    /** What a peer sent that cannot be understood. */
    public static final class BadMessage extends Exception {
        public BadMessage(String why) {
            super(why, null, false, false);
        }
    }

    public static final Codec<ClientMessage> CLIENT = new Codec<>(ClientMessage.class, 1024, 4096);
    public static final Codec<ServerMessage> SERVER = new Codec<>(ServerMessage.class, 1024, 100_000);

    private static final int GZIP_ABOVE = 512;
    /** Nothing may unpack to more than this. */
    private static final int MOST_UNPACKED = 64 << 20;
    private static final int MOST_SHORTS = 16 << 20;

    private final Map<String, Class<?>> byName = new HashMap<>();
    private final int longestString;
    private final int longestList;

    private Codec(Class<M> family, int longestString, int longestList) {
        this.longestString = longestString;
        this.longestList = longestList;
        for (Class<?> type : family.getPermittedSubclasses()) {
            if (byName.put(type.getSimpleName(), type) != null) {
                throw new IllegalStateException("two messages are called " + type.getSimpleName());
            }
        }
    }

    public byte[] encode(M message) {
        try {
            ByteArrayOutputStream raw = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(raw);
            out.writeUTF(message.getClass().getSimpleName());
            write(out, message);
            byte[] body = raw.toByteArray();
            ByteArrayOutputStream framed = new ByteArrayOutputStream(body.length + 1);
            if (body.length > GZIP_ABOVE) {
                framed.write(1);
                try (GZIPOutputStream zip = new GZIPOutputStream(framed)) {
                    zip.write(body);
                }
            } else {
                framed.write(0);
                framed.write(body);
            }
            return framed.toByteArray();
        } catch (IOException | ReflectiveOperationException e) {
            throw new IllegalStateException("cannot encode " + message, e);
        }
    }

    public M decode(byte[] bytes) throws BadMessage {
        if (bytes.length < 2) {
            throw new BadMessage("empty message");
        }
        try {
            DataInputStream in;
            if (bytes[0] == 1) {
                in = new DataInputStream(new ByteArrayInputStream(unzip(bytes)));
            } else if (bytes[0] == 0) {
                in = new DataInputStream(new ByteArrayInputStream(bytes, 1, bytes.length - 1));
            } else {
                throw new BadMessage("unknown packing");
            }
            Class<?> type = byName.get(in.readUTF());
            if (type == null) {
                throw new BadMessage("unknown message");
            }
            @SuppressWarnings("unchecked")
            M message = (M) read(in, type);
            if (in.available() > 0) {
                throw new BadMessage("extra data after the message");
            }
            return message;
        } catch (IOException | ReflectiveOperationException | RuntimeException e) {
            throw e instanceof BadMessage bad ? bad : new BadMessage("malformed message: " + e.getClass().getSimpleName());
        }
    }

    private static byte[] unzip(byte[] bytes) throws IOException, BadMessage {
        try (GZIPInputStream zip = new GZIPInputStream(new ByteArrayInputStream(bytes, 1, bytes.length - 1))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = zip.read(buffer)) > 0) {
                if (out.size() + n > MOST_UNPACKED) {
                    throw new BadMessage("unpacks too large");
                }
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        }
    }

    private void write(DataOutputStream out, Object value) throws IOException, ReflectiveOperationException {
        switch (value) {
            case Integer i -> out.writeInt(i);
            case Long l -> out.writeLong(l);
            case Float f -> out.writeFloat(f);
            case Boolean b -> out.writeBoolean(b);
            case String s -> out.writeUTF(s);
            case short[] shorts -> {
                out.writeInt(shorts.length);
                for (short s : shorts) {
                    out.writeShort(s);
                }
            }
            case List<?> list -> {
                out.writeInt(list.size());
                for (Object item : list) {
                    write(out, item);
                }
            }
            default -> {
                for (RecordComponent component : value.getClass().getRecordComponents()) {
                    write(out, component.getAccessor().invoke(value));
                }
            }
        }
    }

    private Object read(DataInputStream in, java.lang.reflect.Type type) throws IOException, BadMessage,
            ReflectiveOperationException {
        if (type == int.class) {
            return in.readInt();
        }
        if (type == long.class) {
            return in.readLong();
        }
        if (type == float.class) {
            float f = in.readFloat();
            if (!Float.isFinite(f)) {
                throw new BadMessage("not a number");
            }
            return f;
        }
        if (type == boolean.class) {
            return in.readBoolean();
        }
        if (type == String.class) {
            String s = in.readUTF();
            if (s.length() > longestString) {
                throw new BadMessage("text too long");
            }
            return s;
        }
        if (type == short[].class) {
            int length = in.readInt();
            if (length < 0 || length > MOST_SHORTS || length * 2L > in.available()) {
                throw new BadMessage("bad array size");
            }
            short[] shorts = new short[length];
            for (int i = 0; i < length; i++) {
                shorts[i] = in.readShort();
            }
            return shorts;
        }
        if (type instanceof ParameterizedType generic && generic.getRawType() == List.class) {
            int length = in.readInt();
            // Every element takes at least a byte, which bounds the list by what was actually sent.
            if (length < 0 || length > longestList || length > in.available()) {
                throw new BadMessage("bad list size");
            }
            List<Object> list = new ArrayList<>(length);
            for (int i = 0; i < length; i++) {
                list.add(read(in, generic.getActualTypeArguments()[0]));
            }
            return List.copyOf(list);
        }
        if (type == Integer.class) {
            return in.readInt();
        }
        if (type instanceof Class<?> record && record.isRecord() && (record.getEnclosingClass() != null
                || record.getPackageName().startsWith("com.officialgl.neorpg.core"))) {
            RecordComponent[] components = record.getRecordComponents();
            Class<?>[] types = new Class<?>[components.length];
            Object[] values = new Object[components.length];
            for (int i = 0; i < components.length; i++) {
                types[i] = components[i].getType();
                values[i] = read(in, components[i].getGenericType());
            }
            Constructor<?> constructor = record.getDeclaredConstructor(types);
            try {
                return constructor.newInstance(values);
            } catch (InvocationTargetException e) {
                throw new BadMessage("rejected by the message itself");
            }
        }
        throw new BadMessage("unsupported type " + type);
    }
}
