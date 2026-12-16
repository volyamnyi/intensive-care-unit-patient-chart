package com.superhumans.llp.transfer;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Independent field reader for verification. Deliberately does not use the transfer codec. */
final class VerifyValues {
    private VerifyValues() {
    }

    static List<Object> read(ResultSet rows, Manifest.Table table) throws SQLException {
        List<Object> values = new ArrayList<>(table.columns().size());
        for (int i = 1; i <= table.columns().size(); i++) {
            Manifest.Column column = table.columns().get(i - 1);
            values.add(switch (column.kind()) {
                case UUID -> {
                    String text = rows.getString(i);
                    yield text == null ? null : UUID.fromString(text.trim());
                }
                case LONG -> rows.getObject(i, Long.class);
                case INT -> rows.getObject(i, Integer.class);
                case BOOL -> rows.getObject(i, Boolean.class);
                case DATE -> rows.getObject(i, LocalDate.class);
                case TIMESTAMP -> rows.getObject(i, LocalDateTime.class);
                case TIMESTAMPTZ -> {
                    OffsetDateTime value = rows.getObject(i, OffsetDateTime.class);
                    yield value == null ? null : value.toInstant();
                }
                case DECIMAL -> rows.getBigDecimal(i);
                case TEXT, CHAR, JSON -> rows.getString(i);
            });
        }
        return values;
    }

    static boolean equal(Manifest.Column column, Object source, Object target) {
        if (source == null || target == null) {
            return source == target;
        }
        if (column.kind() == Manifest.Kind.TIMESTAMPTZ) {
            return ((Instant) source).equals((Instant) target);
        }
        if (column.kind() == Manifest.Kind.TIMESTAMP) {
            return ((LocalDateTime) source).equals((LocalDateTime) target);
        }
        if (column.kind() == Manifest.Kind.DECIMAL) {
            BigDecimal left = (BigDecimal) source;
            BigDecimal right = (BigDecimal) target;
            return left.scale() == right.scale() && left.compareTo(right) == 0;
        }
        return Objects.equals(source, target);
    }

    static String key(Manifest.Table table, List<Object> row) {
        Object value = row.getFirst();
        if (value == null) {
            throw new TransferException("VERIFY_NULL_KEY");
        }
        return value instanceof UUID uuid ? uuid.toString() : (String) value;
    }
}
