package dev.hoeland;

import java.util.*;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.Vec3d;

/** Render only nearby segments of the twelve outer edges. No block or chunk reads. */
final class Outline {
    enum Style { FIRST, SAVED, REJECTED }
    interface Dot { void put(double x, double y, double z, boolean corner); }

    private static final double PAD = 0.045;
    private static final double RANGE = 30;
    private final DustParticleEffect blue = new DustParticleEffect(0x23C8FF, 1.2f);
    private final DustParticleEffect green = new DustParticleEffect(0x28F08C, 0.95f);
    private final DustParticleEffect red = new DustParticleEffect(0xFF4246, 1.1f);
    private final DustParticleEffect gold = new DustParticleEffect(0xFFBE2D, 1.45f);

    void draw(ServerPlayerEntity p, Box box, Style style, int budget, int frame) {
        Vec3d eye = p.getEyePos();
        DustParticleEffect line = style == Style.SAVED ? green : style == Style.FIRST ? blue : red;
        trace(box, eye.getX(), eye.getY(), eye.getZ(), budget, frame,
            (x,y,z,corner) -> p.getEntityWorld().spawnParticles(p,corner && style == Style.SAVED ? gold : line,
                    false,false,x,y,z,1,0,0,0,0));
    }

    static void trace(Box b, double x, double y, double z, int budget, int frame, Dot dot) {
        double[] low = {b.x0 - PAD, b.y0 - PAD, b.z0 - PAD};
        double[] high = {b.x1 + 1.0 + PAD, b.y1 + 1.0 + PAD, b.z1 + 1.0 + PAD};
        double[] eye = {x,y,z};
        List<double[]> edges = new ArrayList<>(12);
        double total = 0;
        for (int mask = 0; mask < 8; mask++) {
            double[] v = new double[3];
            for (int i = 0; i < 3; i++) v[i] = (mask & (1 << i)) == 0 ? low[i] : high[i];
            double distance = 0;
            for (int i = 0; i < 3; i++) distance += sq(v[i] - eye[i]);
            if (distance <= RANGE * RANGE) {
                dot.put(v[0], v[1], v[2], true);
                budget--;
            }
            for (int axis = 0; axis < 3; axis++) {
                if ((mask & (1 << axis)) != 0) continue;
                int j = (axis + 1) % 3, k = (axis + 2) % 3;
                double remaining = RANGE * RANGE - sq(v[j] - eye[j]) - sq(v[k] - eye[k]);
                if (remaining <= 0) continue;
                double reach = Math.sqrt(remaining);
                double start = Math.max(low[axis], eye[axis] - reach);
                double end = Math.min(high[axis], eye[axis] + reach);
                if (end <= start) continue;
                edges.add(new double[]{v[0],v[1],v[2],axis,start,end});
                total += end - start;
            }
        }
        // Reserve one sample per visible edge, then distribute the rest by length.
        if (edges.isEmpty()) return;
        double density = Math.min(2.2, (budget - edges.size()) / total);
        double shift = 0.25 + (frame % 4) * 0.16;
        for (double[] e : edges) {
            double length = e[5] - e[4];
            int n = 1 + (int) (length * density);
            for (int i = 0; i < n; i++) {
                e[(int)e[3]] = e[4] + length * (i + shift) / n;
                dot.put(e[0], e[1], e[2], false);
            }
        }
    }

    private static double sq(double n) { return n * n; }
}
