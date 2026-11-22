package com.superhumans.medicationsheet.pdf;

import com.superhumans.exception.BadRequestException;
import com.superhumans.medicationsheet.pdf.PrescriptionPdfPagePlan.Block;
import com.superhumans.medicationsheet.pdf.PrescriptionPdfPagePlan.Geometry;
import com.superhumans.medicationsheet.pdf.PrescriptionPdfPagePlan.Header;
import com.superhumans.medicationsheet.pdf.PrescriptionPdfPagePlan.Placed;
import com.superhumans.medicationsheet.pdf.PrescriptionPdfPagePlan.SlotSignatures;
import com.superhumans.medicationsheet.pdf.PrescriptionPdfSnapshot.Execution;
import com.superhumans.medicationsheet.pdf.PrescriptionPdfSnapshot.Part;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

import static com.superhumans.medicationsheet.pdf.PrescriptionPdfLayout.*;

@Service
public final class PrescriptionPdfPagePlanner {
    public List<PrescriptionPdfPagePlan> plan(PrescriptionPdfSnapshot snapshot, Header header,
            Map<UUID, String> logins, LocalDate from, LocalDate to) {
        if ((from == null) != (to == null) || (from != null && from.isAfter(to))) {
            throw new BadRequestException("Передайте обидві межі періоду в календарному порядку.");
        }
        var weeks = PrescriptionPdfPrintModel.weeks(snapshot, from, to);
        if (weeks.isEmpty()) {
            return List.of();
        }
        PrescriptionPdfLayout metrics = new PrescriptionPdfLayout();
        List<PrescriptionPdfPagePlan> pages = new ArrayList<>();
        weeks.forEach((week, orders) -> {
            Deque<Block> queue = new ArrayDeque<>();
            int[] number = {0};
            orders.forEach((order, cells) -> queue.add(metrics.measure(PrescriptionPdfPrintModel.group(
                    order, ++number[0], week, cells))));
            while (!queue.isEmpty()) {
                pages.add(nextPage(queue, pages.size(), week, header, logins, metrics));
            }
        });
        return List.copyOf(pages);
    }

    private PrescriptionPdfPagePlan nextPage(Deque<Block> queue, int index, LocalDate week, Header header,
            Map<UUID, String> logins, PrescriptionPdfLayout metrics) {
        Geometry g = metrics.geometry(header, index);
        float budget = g.footerTop() - g.bodyTop();
        float used = 0;
        List<Block> accepted = new ArrayList<>();
        while (!queue.isEmpty() && accepted.size() < PAIRS) {
            Block b = queue.peek();
            float height = pairHeight(b);
            if (used + height <= budget + 0.001f) {
                accepted.add(b);
                used += height;
                queue.remove();
            } else {
                if (accepted.isEmpty()) {
                    queue.remove();
                    accepted.add(splitLabel(b, budget, queue));
                }
                break;
            }
        }
        List<Placed> placed = new ArrayList<>();
        float y = g.bodyTop();
        for (Block b : accepted) {
            float height = pairHeight(b);
            placed.add(new Placed(b, y, height));
            y += height;
        }
        return new PrescriptionPdfPagePlan(index, week, header, g, List.copyOf(placed),
                signatures(accepted, logins));
    }

    /** Extremely long labels continue on another compact pair; only the first fragment owns marks. */
    private Block splitLabel(Block b, float budget, Deque<Block> queue) {
        int fit = (int) Math.floor(budget / LEADING);
        if (fit < 1 || b.label().size() <= fit) {
            throw overflow();
        }
        List<String> continuation = new ArrayList<>();
        continuation.add("Позиція №" + b.number() + " (продовження)");
        continuation.addAll(b.label().subList(fit, b.label().size()));
        queue.addFirst(new Block(b.itemId(), b.number(), List.copyOf(continuation), Map.of()));
        return new Block(b.itemId(), b.number(), List.copyOf(b.label().subList(0, fit)), b.owners());
    }

    private List<SlotSignatures> signatures(List<Block> blocks, Map<UUID, String> logins) {
        List<SlotSignatures> signatures = new ArrayList<>(SLOTS);
        for (int slot = 0; slot < SLOTS; slot++) {
            List<Part> parts = new ArrayList<>();
            List<Execution> events = new ArrayList<>();
            for (Block b : blocks) {
                var cell = b.owners().get(slot);
                if (cell != null) {
                    parts.addAll(cell.parts());
                    events.addAll(cell.events());
                }
            }
            String doctor = String.join(", ", PrescriptionPdfPrintModel.signers(parts, List.of(), true, logins));
            String nurse = String.join(", ", PrescriptionPdfPrintModel.signers(parts,
                    events.stream().sorted(Execution.CHRONOLOGY).toList(), false, logins));
            signatures.add(new SlotSignatures(doctor, nurse));
        }
        return List.copyOf(signatures);
    }
}
