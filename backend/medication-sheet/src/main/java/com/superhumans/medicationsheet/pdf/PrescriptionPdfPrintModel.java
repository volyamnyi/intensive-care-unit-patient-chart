package com.superhumans.medicationsheet.pdf;

import com.superhumans.medicationsheet.pdf.PrescriptionPdfSnapshot.Execution;
import com.superhumans.medicationsheet.pdf.PrescriptionPdfSnapshot.Order;
import com.superhumans.medicationsheet.pdf.PrescriptionPdfSnapshot.Part;
import com.superhumans.medicationsheet.pdf.PrescriptionPdfSnapshot.Row;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;

/** The print unit is a named order + planned date + stored period. Neither role implies the other. */
final class PrescriptionPdfPrintModel {
    static final Comparator<Order> ORDER = Comparator.comparingInt(Order::sortOrder).thenComparing(Order::id);

    record Key(UUID order, LocalDate date, String period) { }
    record Cell(Key key, List<Part> parts, List<Execution> events) {
        String plan() {
            if (parts.stream().anyMatch(Part::cancelled)) {
                return "×";
            }
            return parts.stream().anyMatch(Part::planned) ? "+" : "";
        }

        boolean done() {
            return parts.stream().anyMatch(p -> p.completed() || p.finished()) || events.stream().anyMatch(Execution::confirmed);
        }

        int periodIndex() {
            return PrescriptionPdfPeriod.CODES.indexOf(key.period());
        }
    }

    private record PartSource(Key key, Part part) { }
    private static final class Sources {
        final Map<UUID, Part> parts = new TreeMap<>();
        final List<Execution> events = new ArrayList<>();
    }

    /** Validate the whole graph before slicing by range; the same event ID is one medical fact. */
    static Map<LocalDate, Map<Order, List<Cell>>> weeks(PrescriptionPdfSnapshot snapshot, LocalDate from, LocalDate to) {
        Map<UUID, Order> orders = new HashMap<>();
        Map<UUID, PartSource> partIds = new HashMap<>();
        Map<UUID, Execution> eventIds = new HashMap<>();
        Map<Key, Sources> slots = new HashMap<>();
        LocalDate anchor = from == null ? snapshot.firstDay() : from;
        for (Row row : snapshot.rows()) {
            Part p = row.part();
            if (row.date() == null || row.order() == null || row.order().id() == null || p == null
                    || p.id() == null || p.dayId() == null || snapshot.firstDay() == null || row.date().isBefore(snapshot.firstDay())) {
                throw invalidGraph();
            }
            unique(orders, row.order().id(), row.order());
            Key key = new Key(row.order().id(), row.date(), PrescriptionPdfPeriod.normalize(p.period()));
            unique(partIds, p.id(), new PartSource(key, p));
            Sources sources = slots.computeIfAbsent(key, ignored -> new Sources());
            sources.parts.put(p.id(), p);
            Execution e = row.event();
            if (e != null) {
                if (e.id() == null || !p.id().equals(e.partId())) {
                    throw invalidGraph();
                }
                if (unique(eventIds, e.id(), e)) {
                    sources.events.add(e);
                }
            }
        }
        Map<LocalDate, Map<Order, List<Cell>>> result = new TreeMap<>();
        slots.forEach((key, sources) -> {
            Cell cell = new Cell(key, List.copyOf(sources.parts.values()), sources.events.stream().sorted(Execution.CHRONOLOGY).toList());
            if (key.date().isBefore(anchor) || (to != null && key.date().isAfter(to))
                    || (cell.periodIndex() >= 0 && cell.events().isEmpty() && cell.parts().stream().noneMatch(Part::meaningful))) {
                return;
            }
            LocalDate start = anchor.plusWeeks(ChronoUnit.DAYS.between(anchor, key.date()) / 7);
            result.computeIfAbsent(start, ignored -> new TreeMap<>(ORDER))
                    .computeIfAbsent(orders.get(key.order()), ignored -> new ArrayList<>()).add(cell);
        });
        result.values().forEach(week -> week.values().forEach(cells -> cells.sort(Comparator
                .comparing((Cell c) -> c.key().date()).thenComparingInt(Cell::periodIndex).thenComparing(c -> c.key().period()))));
        return result;
    }

    private static <T> boolean unique(Map<UUID, T> seen, UUID id, T value) {
        T previous = seen.putIfAbsent(id, value);
        if (previous != null && !previous.equals(value)) {
            throw invalidGraph();
        }
        return previous == null;
    }

    private static IllegalStateException invalidGraph() {
        return new IllegalStateException("Inconsistent prescription PDF source graph");
    }

    record Group(Order order, int number, String label, Map<Integer, Cell> slots) { }

    static Group group(Order order, int number, LocalDate week, List<Cell> cells) {
        List<String> plannedDoses = cells.stream()
                .flatMap(cell -> cell.parts().stream())
                .filter(part -> part.planned() || part.cancelled())
                .map(Part::dose)
                .filter(PrescriptionPdfSnapshot::present)
                .distinct()
                .toList();
        List<String> labels = new ArrayList<>();
        add(labels, "", order.name());
        if (labels.isEmpty()) {
            labels.add("Позиція №" + number);
        }
        add(labels, "", order.method());
        add(labels, "", order.regime());
        if (plannedDoses.size() == 1) {
            add(labels, "Планова доза: ", plannedDoses.getFirst());
        }
        Map<Integer, Cell> slots = new LinkedHashMap<>();
        for (Cell cell : cells) {
            if (cell.periodIndex() >= 0) {
                slots.put((int) ChronoUnit.DAYS.between(week, cell.key().date()) * 4 + cell.periodIndex(), cell);
            }
        }
        return new Group(order, number, String.join(" · ", labels), Map.copyOf(slots));
    }

    static List<String> signers(List<Part> parts, List<Execution> events, boolean doctor,
            Map<UUID, String> logins) {
        LinkedHashSet<String> names = new LinkedHashSet<>();
        if (doctor) {
            parts.stream().filter(p -> p.planned() || p.cancelled())
                    .map(Part::doctorName).map(name -> signer(name, logins))
                    .filter(PrescriptionPdfSnapshot::present).forEach(names::add);
        } else {
            events.stream().filter(Execution::confirmed).map(Execution::executedBy)
                    .filter(Objects::nonNull)
                    .map(logins::get).filter(PrescriptionPdfSnapshot::present).forEach(names::add);
            if (names.isEmpty()) {
                parts.stream().filter(p -> p.completed() || p.finished())
                        .map(Part::nurseName).map(PrescriptionPdfPrintModel::legacyNurse)
                        .filter(PrescriptionPdfSnapshot::present).forEach(names::add);
            }
        }
        return List.copyOf(names);
    }

    private static String signer(String stored, Map<UUID, String> logins) {
        if (!PrescriptionPdfSnapshot.present(stored)) {
            return "";
        }
        try {
            return logins.getOrDefault(UUID.fromString(stored.strip()), "");
        } catch (IllegalArgumentException ex) {
            return "";
        }
    }

    private static String legacyNurse(String stored) {
        if (!PrescriptionPdfSnapshot.present(stored)) {
            return "";
        }
        String primary = stored.strip().split("/2P:", 2)[0].strip();
        return primary;
    }

    private static void add(List<String> list, String prefix, String value) {
        if (PrescriptionPdfSnapshot.present(value)) {
            list.add(prefix + value.strip());
        }
    }

    private PrescriptionPdfPrintModel() { }
}
