package com.superhumans.llp.transfer;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Typed JDBC binding used only by the transfer path. */
final class TransferValues {
    record Row(List<Object> values) {
        Row {
            values = java.util.Collections.unmodifiableList(new ArrayList<>(values));
        }

        Object get(int index) {
            return values.get(index);
        }
    }

    private TransferValues() {
    }

    static Row readSource(ResultSet rows, Manifest.Table table) throws SQLException {
        List<Object> values = new ArrayList<>(table.columns().size());
        for (int i = 0; i < table.columns().size(); i++) {
            values.add(readSource(rows, i + 1, table.columns().get(i)));
        }
        return new Row(values);
    }

    private static Object readSource(ResultSet rows, int index, Manifest.Column column) throws SQLException {
        return switch (column.kind()) {
            case UUID -> {
                String text = rows.getString(index);
                yield text == null ? null : UUID.fromString(text.trim());
            }
            case LONG -> rows.getObject(index, Long.class);
            case INT -> rows.getObject(index, Integer.class);
            case BOOL -> rows.getObject(index, Boolean.class);
            case DATE -> rows.getObject(index, LocalDate.class);
            case TIMESTAMP -> rows.getObject(index, LocalDateTime.class);
            case TIMESTAMPTZ -> {
                OffsetDateTime value = rows.getObject(index, OffsetDateTime.class);
                yield value == null ? null : value.toInstant();
            }
            case DECIMAL -> rows.getBigDecimal(index);
            case TEXT, CHAR, JSON -> rows.getString(index);
        };
    }

    static Row readTarget(ResultSet rows, Manifest.Table table) throws SQLException {
        List<Object> values = new ArrayList<>(table.columns().size());
        for (int i = 0; i < table.columns().size(); i++) {
            values.add(readTarget(rows, i + 1, table.columns().get(i)));
        }
        return new Row(values);
    }

    private static Object readTarget(ResultSet rows, int index, Manifest.Column column) throws SQLException {
        return switch (column.kind()) {
            case UUID -> {
                String text = rows.getString(index);
                yield text == null ? null : UUID.fromString(text.trim());
            }
            case LONG -> rows.getObject(index, Long.class);
            case INT -> rows.getObject(index, Integer.class);
            case BOOL -> rows.getObject(index, Boolean.class);
            case DATE -> rows.getObject(index, LocalDate.class);
            case TIMESTAMP -> rows.getObject(index, LocalDateTime.class);
            case TIMESTAMPTZ -> {
                OffsetDateTime value = rows.getObject(index, OffsetDateTime.class);
                yield value == null ? null : value.toInstant();
            }
            case DECIMAL -> rows.getBigDecimal(index);
            case TEXT, CHAR, JSON -> rows.getString(index);
        };
    }

    static void bind(PreparedStatement statement, Manifest.Table table, Row row, int offset)
            throws SQLException {
        for (int i = 0; i < table.columns().size(); i++) {
            Manifest.Column column = table.columns().get(i);
            Object value = row.get(i);
            int parameter = offset + i;
            if (value == null) {
                statement.setNull(parameter, sqlType(column.kind()));
            } else {
                switch (column.kind()) {
                    case UUID -> statement.setString(parameter, value.toString());
                    case LONG -> statement.setLong(parameter, (Long) value);
                    case INT -> statement.setInt(parameter, (Integer) value);
                    case BOOL -> statement.setBoolean(parameter, (Boolean) value);
                    case DATE, TIMESTAMP -> statement.setObject(parameter, value);
                    case TIMESTAMPTZ -> statement.setObject(parameter,
                            ((Instant) value).atOffset(ZoneOffset.UTC));
                    case DECIMAL -> statement.setBigDecimal(parameter, (BigDecimal) value);
                    case TEXT, CHAR, JSON -> statement.setString(parameter, (String) value);
                }
            }
        }
    }

    static String key(Manifest.Table table, Row row) {
        Object value = row.get(0);
        if (value == null) {
            throw new TransferException("TRANSFER_NULL_KEY");
        }
        return value instanceof UUID uuid ? uuid.toString() : (String) value;
    }

    static Object keyValue(Manifest.Table table, String text) {
        return table.keyKind() == Manifest.Kind.UUID ? UUID.fromString(text) : text;
    }

    static void checkTargetLength(Manifest.Table table, Row row) {
        for (int i = 0; i < table.columns().size(); i++) {
            Manifest.Column column = table.columns().get(i);
            if ((column.kind() == Manifest.Kind.TEXT || column.kind() == Manifest.Kind.CHAR)
                    && column.length() > 0 && row.get(i) instanceof String text
                    && text.length() > column.length()) {
                throw new TransferException("TRANSFER_UTF16_LENGTH: " + table.name() + "." + column.name());
            }
        }
    }

    static String digest(Manifest.Table table, Row row) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (int i = 0; i < table.columns().size(); i++) {
                Manifest.Column column = table.columns().get(i);
                Object value = row.get(i);
                if (value == null) {
                    digest.update((byte) 0);
                    continue;
                }
                digest.update((byte) 1);
                byte[] tag = column.kind().name().getBytes(StandardCharsets.US_ASCII);
                digest.update((byte) tag.length);
                digest.update(tag);
                switch (column.kind()) {
                    case UUID -> {
                        UUID uuid = (UUID) value;
                        digest.update(ByteBuffer.allocate(16)
                                .putLong(uuid.getMostSignificantBits())
                                .putLong(uuid.getLeastSignificantBits()).array());
                    }
                    case LONG -> digest.update(ByteBuffer.allocate(8).putLong((Long) value).array());
                    case INT -> digest.update(ByteBuffer.allocate(4).putInt((Integer) value).array());
                    case BOOL -> digest.update((byte) ((Boolean) value ? 1 : 0));
                    case DATE -> digest.update(ByteBuffer.allocate(4)
                            .putInt((int) ((LocalDate) value).toEpochDay()).array());
                    case TIMESTAMP -> digest.update(ByteBuffer.allocate(8)
                            .putLong(micros((LocalDateTime) value)).array());
                    case TIMESTAMPTZ -> digest.update(ByteBuffer.allocate(8)
                            .putLong(micros((Instant) value)).array());
                    case DECIMAL -> {
                        BigDecimal decimal = (BigDecimal) value;
                        byte[] unscaled = decimal.unscaledValue().toByteArray();
                        ByteBuffer buffer = ByteBuffer.allocate(8 + unscaled.length);
                        buffer.putInt(decimal.scale()).putInt(unscaled.length).put(unscaled);
                        digest.update(buffer.array());
                    }
                    case TEXT, CHAR, JSON -> {
                        byte[] text = ((String) value).getBytes(StandardCharsets.UTF_8);
                        digest.update(ByteBuffer.allocate(4).putInt(text.length).array());
                        digest.update(text);
                    }
                }
            }
            return Manifest.hex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static long micros(LocalDateTime value) {
        if (value.getNano() % 1000 != 0) {
            throw new TransferException("TRANSFER_PRECISION");
        }
        return Math.addExact(Math.multiplyExact(value.toEpochSecond(ZoneOffset.UTC), 1_000_000L),
                value.getNano() / 1000L);
    }

    private static long micros(Instant value) {
        if (value.getNano() % 1000 != 0) {
            throw new TransferException("TRANSFER_PRECISION");
        }
        return Math.addExact(Math.multiplyExact(value.getEpochSecond(), 1_000_000L),
                value.getNano() / 1000L);
    }

    private static int sqlType(Manifest.Kind kind) {
        return switch (kind) {
            case UUID -> Types.CHAR;
            case LONG -> Types.BIGINT;
            case INT -> Types.INTEGER;
            case BOOL -> Types.BIT;
            case DATE -> Types.DATE;
            case TIMESTAMP -> Types.TIMESTAMP;
            case TIMESTAMPTZ -> Types.TIMESTAMP_WITH_TIMEZONE;
            case DECIMAL -> Types.DECIMAL;
            case TEXT, JSON -> Types.NVARCHAR;
            case CHAR -> Types.CHAR;
        };
    }
}
