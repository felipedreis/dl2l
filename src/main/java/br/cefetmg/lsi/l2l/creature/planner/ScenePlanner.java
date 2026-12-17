package br.cefetmg.lsi.l2l.creature.planner;

import ai.djl.inference.Predictor;
import ai.djl.ndarray.NDArray;
import ai.djl.ndarray.NDList;
import ai.djl.ndarray.NDManager;
import ai.djl.ndarray.types.Shape;
import br.cefetmg.lsi.l2l.cluster.settings.PlannerSettings;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.arbiter.HomeostaticValue;
import br.cefetmg.lsi.l2l.creature.common.Action;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.creature.components.FullAppraisal;
import br.cefetmg.lsi.l2l.creature.ml.SceneEncoding;
import br.cefetmg.lsi.l2l.creature.ml.SceneHistory;
import br.cefetmg.lsi.l2l.creature.ml.SceneModelExtension;
import br.cefetmg.lsi.l2l.creature.ml.SceneModelScales;
import br.cefetmg.lsi.l2l.world.Self;
import br.cefetmg.lsi.l2l.world.WorldObjectType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Planning with a scene world model (docs/plans/a6-planner-in-creature.md). For every first (act, target) of the creature's scene the
 * model is rolled forward {@code depth} cycles, expanding every act the creature's own affordance rules allow on the predicted scene;
 * for each first (act, target) only the best {@code beam} continuations are kept at each depth. A step is worth
 * {@code V(K|H) = d(H) - d(H+K)} (HomeostaticValue) for the model's predicted change K of the drives, discounted by {@code discount}
 * per cycle; a first (act, target) is worth the best total at the last depth; the planner takes the best (ties at random).
 * Slots are built exactly as in {@link SceneShadow}; the whole scene is predicted and fed back at every step. One instance per
 * creature, used on its thread. Any failure switches the planner off (the arbiter's pick stands).
 */
public class ScenePlanner implements AutoCloseable {

    private static final Logger logger = Logger.getLogger(ScenePlanner.class.getName());
    private static final int CHUNK = 1024;
    private static final int S = SceneEncoding.MAX_SLOTS, FEAT = SceneEncoding.FEATURES, N = SceneEncoding.DRIVES;

    /** The value of one first (act, target). */
    public record Value(int rank, ActionType action, double q) {}

    /** All first (act, target) values, the one taken, and how long the plan took. */
    public record Plan(List<Value> values, Value best, double millis) {}

    private static final class Node {
        int n;
        int[] type;
        WorldObjectType[] obj;
        SequentialId[] id;
        double[] dist, sin, cos;
        boolean[] contact, alive;
        double[] h;
        long[] hA;
        float[] hD;
        double cum;
        int first;
        Node parent;
        int pSlot, pAct;   // the (slot, act) that led here from the parent

        Node copy() {
            Node c = new Node();
            c.n = n; c.type = type; c.obj = obj; c.id = id;
            c.dist = dist.clone(); c.sin = sin.clone(); c.cos = cos.clone();
            c.contact = contact.clone(); c.alive = alive.clone();
            c.h = h.clone(); c.hA = hA.clone(); c.hD = hD.clone();
            c.cum = cum; c.first = first;
            return c;
        }
    }

    private final PlannerSettings cfg;
    private final Predictor<NDList, NDList> predictor;
    private final boolean window;
    private final int W;
    private final HomeostaticValue value = HomeostaticValue.defaults();
    private final SceneHistory history = new SceneHistory();
    private final Random rng;
    private boolean failed = false;
    private Node lastRoot, lastLeaf, planRoot;
    private double lastCorr = Double.NaN, reasonCorr = Double.NaN, reasonEp = Double.NaN, reasonEs = Double.NaN;
    /** Squared error of the plan's predicted changes, and of predicting no change at all, against the observed changes (mean over the components, each in the model's own units). */
    private double ePlan, eStill;
    /** Where the last plan's time went, in nanoseconds, and its size: rows sent to the model, model calls. */
    public long nsBuild, nsModel, nsApply, nsAfford; public int lastRows, lastCalls;

    public ScenePlanner(SceneModelExtension.Impl ext, PlannerSettings cfg, long seed) {
        this.cfg = cfg;
        this.window = cfg.model().equals("v4");
        this.W = window ? SceneEncoding.HISTORY_WINDOW : 1;
        this.predictor = ext.model(cfg.model()).newPredictor();
        this.rng = new Random(seed);
        this.scales = ext.scales(cfg.model());
    }

    /** One step of the plan still to execute: the act, the object it targets (by id), the slot of that object, and the scene the model predicted before the step. */
    private record Step(ActionType act, SequentialId target, int slot, Node before) {}

    /** What the planner decided this cycle: a fresh plan (non-null {@code plan}) or the next step of the plan kept from earlier. */
    public record Decision(int rank, ActionType action, String reason, Plan plan, double corr, double ePlan, double eStill) {}

    private final java.util.ArrayDeque<Step> cache = new java.util.ArrayDeque<>();
    private final SceneModelScales scales;
    private ActionType issuedAct;
    private SequentialId issuedTarget;
    private String nextReason = "fresh";

    /** What the creature really did this cycle: if it is not what the planner asked for (a gate or another rule overrode it), the plan kept is dropped. */
    public void record(long cycle, ActionType executed, SequentialId target, double[] levels) {
        history.record(cycle, executed, levels);
        if (issuedAct != null && (issuedAct != executed || !java.util.Objects.equals(issuedTarget, target))) {
            cache.clear();
            nextReason = "overridden";
        }
        issuedAct = null;
    }

    /** Only for the benchmark and tests that do not run a creature. */
    public void record(long cycle, ActionType executed, double[] levels) {
        history.record(cycle, executed, levels);
    }

    /**
     * The next action: the next step of the plan kept from earlier while the changes observed since it was made stay positively correlated with the
     * changes the model predicted for this step ({@link #mismatch}), otherwise a new plan.
     * Null when nothing could be planned. {@code possible} are the creature's actions this cycle (the affordance rules applied to the real scene).
     */
    public Decision decide(long cycle, List<Perception> candidates, double[] levels, List<Action> possible) {
        if (failed) return null;
        try {
            while (!cache.isEmpty()) {
                Step st = cache.peekFirst();
                int r = -1;
                for (int i = 0; i < candidates.size(); i++) if (st.target() != null && st.target().equals(candidates.get(i).id)) { r = i; break; }
                String bad = null;
                if (r < 0) {
                    bad = "target_gone";
                } else {
                    final Perception tp = candidates.get(r);
                    if (possible.stream().noneMatch(a -> a.type == st.act() && a.perception == tp)) bad = "act_unavailable";
                }
                lastCorr = Double.NaN;
                if (bad != null) { ePlan = eStill = Double.NaN; }
                if (bad == null) {
                    double r2 = correlationNow(st, candidates, levels);
                    lastCorr = r2;
                    if (!Double.isNaN(r2)) {
                        if (r2 <= cfg.correlation()) bad = "mismatch";
                    } else if (!(ePlan < 1.0 || ePlan < eStill)) {
                        // no variation in one of the two vectors, so no correlation: the plan stays while its squared error is within one typical
                        // one-step change of the model (units are the model's own, so 1 is that change) or it beats "nothing changes"
                        bad = "error_vs_still";
                    }
                }
                if (bad != null) { cache.clear(); nextReason = bad; reasonCorr = lastCorr; reasonEp = ePlan; reasonEs = eStill; break; }
                cache.removeFirst();
                issuedAct = st.act();
                issuedTarget = st.target();
                return new Decision(r, st.act(), "cached", null, lastCorr, ePlan, eStill);
            }
            Plan p = doPlan(cycle, candidates, levels);
            if (p == null) return null;
            String reason = nextReason;
            nextReason = "fresh";
            double corrAtReplan = reasonCorr;
            reasonCorr = Double.NaN;
            double rEp = reasonEp, rEs = reasonEs;
            reasonEp = reasonEs = Double.NaN;
            cache.clear();
            planRoot = lastRoot;
            // the rest of the best path: steps 2.. (step 1 is executed now)
            java.util.ArrayList<Node> path = new java.util.ArrayList<>();
            for (Node nd = lastLeaf; nd != null && nd != lastRoot; nd = nd.parent) path.add(0, nd);
            for (int k = 1; k < path.size(); k++) {
                Node nd = path.get(k);
                cache.addLast(new Step(SceneEncoding.ACTIONS.get(nd.pAct), lastRoot.id[nd.pSlot], nd.pSlot, path.get(k - 1)));
            }
            issuedAct = p.best().action();
            issuedTarget = candidates.get(p.best().rank()).id;
            return new Decision(p.best().rank(), p.best().action(), reason, p, corrAtReplan, rEp, rEs);
        } catch (RuntimeException e) {
            failed = true;
            logger.log(Level.WARNING, "ScenePlanner: switched off after a failure", e);
            return null;
        }
    }

    /**
     * How well the changes the model predicted since the plan was made (every object still in the scene: presence, distance, bearing,
     * contact; and the four drives, each divided by the model's own one-step scale) against the changes observed now: their Pearson correlation,
     * or, when one vector has no variation and the correlation is undefined, the squared error {@link #ePlan} (kept below 1, or below {@link #eStill}).
     */
    private double correlationNow(Step st, List<Perception> candidates, double[] levels) {
        Node pred = st.before(), root = planRoot;
        java.util.ArrayList<Double> p = new java.util.ArrayList<>(), o = new java.util.ArrayList<>();
        for (int i = 0; i < root.n; i++) {
            if (!root.alive[i]) continue;
            Perception ob = null;
            for (Perception c : candidates) if (root.id[i] != null && root.id[i].equals(c.id)) { ob = c; break; }
            p.add(pred.alive[i] ? 0.0 : -1.0);
            o.add(ob != null ? 0.0 : -1.0);
            if (root.type[i] == SceneEncoding.SELF_TYPE) continue;   // self
            if (pred.alive[i] && ob != null) {
                double dScale = scales.distance();
                p.add((pred.dist[i] - root.dist[i]) / dScale);
                o.add((ob.distance - root.dist[i]) / dScale);
                p.add((pred.sin[i] - root.sin[i]) / scales.sine());
                o.add((Math.sin(ob.angle) - root.sin[i]) / scales.sine());
                p.add((pred.cos[i] - root.cos[i]) / scales.cosine());
                o.add((Math.cos(ob.angle) - root.cos[i]) / scales.cosine());
                boolean contactNow = ob.distance <= FullAppraisal.contactDistance(root.obj[i]);
                p.add((pred.contact[i] ? 1.0 : 0.0) - (root.contact[i] ? 1.0 : 0.0));
                o.add((contactNow ? 1.0 : 0.0) - (root.contact[i] ? 1.0 : 0.0));
            }
        }
        for (int d = 0; d < N; d++) {
            p.add((pred.h[d] - root.h[d]) / scales.driveChange(d));
            o.add((levels[d] - root.h[d]) / scales.driveChange(d));
        }
        double sp = 0, ss = 0;
        for (int i = 0; i < p.size(); i++) {
            sp += (o.get(i) - p.get(i)) * (o.get(i) - p.get(i));
            ss += o.get(i) * o.get(i);
        }
        ePlan = sp / p.size();
        eStill = ss / p.size();
        return correlation(p, o);
    }

    /** Pearson correlation of two vectors, NaN when either has no variation. */
    public static double correlation(List<Double> a, List<Double> b) {
        int n = a.size();
        double ma = 0, mb = 0;
        for (int i = 0; i < n; i++) { ma += a.get(i); mb += b.get(i); }
        ma /= n; mb /= n;
        double cov = 0, va = 0, vb = 0;
        for (int i = 0; i < n; i++) {
            double x = a.get(i) - ma, y = b.get(i) - mb;
            cov += x * y; va += x * x; vb += y * y;
        }
        if (va < 1e-12 || vb < 1e-12) return Double.NaN;
        return cov / Math.sqrt(va * vb);
    }



    /** The plan for this cycle's scene, or null when nothing could be planned (no model call possible, or the planner is off after a failure). */
    public Plan plan(long cycle, List<Perception> candidates, double[] levels) {
        if (failed) return null;
        try {
            return doPlan(cycle, candidates, levels);
        } catch (RuntimeException e) {
            failed = true;
            logger.log(Level.WARNING, "ScenePlanner: switched off after a failure", e);
            return null;
        }
    }

    private Plan doPlan(long cycle, List<Perception> candidates, double[] levels) {
        long t0 = System.nanoTime();
        nsBuild = nsModel = nsApply = nsAfford = 0; lastRows = 0; lastCalls = 0;
        // root scene: the candidates the model knows, in candidate-set order, at most S
        Node root = new Node();
        int[] rankOf = new int[S];
        root.type = new int[S]; root.obj = new WorldObjectType[S]; root.id = new SequentialId[S];
        root.dist = new double[S]; root.sin = new double[S]; root.cos = new double[S];
        root.contact = new boolean[S]; root.alive = new boolean[S];
        SceneEncoding.SceneSlots sc = SceneEncoding.slotsOf(candidates);
        int n = 0;
        for (int k = 0; k < sc.slots().size() && n < S; k++) {
            int r = sc.candidateRankOfSlot().get(k);
            Perception p = candidates.get(r);
            SceneEncoding.Slot s = sc.slots().get(k);
            root.type[n] = s.typeIndex(); root.obj[n] = p.objectType.getOrElse(null); root.id[n] = p.id;
            root.dist[n] = s.distance(); root.sin[n] = s.sine(); root.cos[n] = s.cosine(); root.contact[n] = s.contact(); root.alive[n] = true;
            rankOf[n++] = r;
        }
        root.n = n;
        if (n == 0) return null;
        root.h = levels.clone();
        root.hA = new long[W];
        root.hD = new float[W * N];
        for (int l = 1; l <= W; l++) history.token(cycle, l, levels, root.hA, l - 1, root.hD, (l - 1) * N);

        List<Node> layer = new ArrayList<>(List.of(root));
        List<int[]> firsts = new ArrayList<>(); // {slot, action}
        for (int depth = 1; depth <= cfg.depth(); depth++) {
            long ta = System.nanoTime();
            List<int[]> rows = new ArrayList<>(); // {node, slot, action}
            boolean[] hasRows = new boolean[layer.size()];
            for (int ni = 0; ni < layer.size(); ni++) {
                Node nd = layer.get(ni);
                for (int i = 0; i < nd.n; i++) {
                    if (!nd.alive[i]) continue;
                    Perception p = new Perception(nd.obj[i], nd.id[i], nd.dist[i], Math.atan2(nd.sin[i], nd.cos[i]));
                    for (Action a : FullAppraisal.actionsForPerception(p)) {
                        int ai = SceneEncoding.actionIndex(a.type);
                        if (ai >= 0) { rows.add(new int[]{ni, i, ai}); hasRows[ni] = true; }
                    }
                }
            }
            nsAfford += System.nanoTime() - ta;
            if (rows.isEmpty()) break;
            lastRows += rows.size();
            List<Node> children = new ArrayList<>(rows.size());
            double gamma = Math.pow(cfg.discount(), depth - 1);
            for (int from = 0; from < rows.size(); from += CHUNK) {
                List<int[]> chunk = rows.subList(from, Math.min(rows.size(), from + CHUNK));
                step(layer, chunk, children, gamma);
            }
            if (depth > 1) {
                // a scene with no object left to act on (all predicted gone) has nothing more to do: it keeps its total
                for (int ni = 0; ni < layer.size(); ni++) if (!hasRows[ni]) children.add(layer.get(ni));
            }
            if (depth == 1) {
                for (int k = 0; k < rows.size(); k++) {
                    children.get(k).first = k;
                    firsts.add(new int[]{rows.get(k)[1], rows.get(k)[2]});
                }
            }
            // keep, for every first (act, target), its best `beam` continuations
            List<List<Node>> byFirst = new ArrayList<>();
            for (int k = 0; k < firsts.size(); k++) byFirst.add(new ArrayList<>());
            for (Node c : children) byFirst.get(c.first).add(c);
            layer = new ArrayList<>();
            for (List<Node> g : byFirst) {
                g.sort((a, b) -> Double.compare(b.cum, a.cum));
                layer.addAll(g.subList(0, Math.min(cfg.beam(), g.size())));
            }
        }
        lastRoot = root;
        double[] best = new double[firsts.size()];
        Arrays.fill(best, Double.NEGATIVE_INFINITY);
        for (Node nd : layer) best[nd.first] = Math.max(best[nd.first], nd.cum);
        List<Value> values = new ArrayList<>();
        double top = Double.NEGATIVE_INFINITY;
        for (int k = 0; k < firsts.size(); k++) {
            values.add(new Value(rankOf[firsts.get(k)[0]], SceneEncoding.ACTIONS.get(firsts.get(k)[1]), best[k]));
            top = Math.max(top, best[k]);
        }
        List<Value> tied = new ArrayList<>();
        for (Value v : values) if (v.q() >= top - 1e-9) tied.add(v);
        Value pick = tied.get(rng.nextInt(tied.size()));
        int pickIdx = values.indexOf(pick);
        lastLeaf = null;
        for (Node nd : layer) if (nd.first == pickIdx && (lastLeaf == null || nd.cum > lastLeaf.cum)) lastLeaf = nd;
        return new Plan(values, pick, (System.nanoTime() - t0) / 1e6);
    }

    /** One model call for a chunk of (node, slot, act) rows; appends the child nodes in row order. */
    private void step(List<Node> layer, List<int[]> rows, List<Node> out, double gamma) {
        long tStep = System.nanoTime();
        int B = rows.size();
        float[] feat = new float[B * S * FEAT], mask = new float[B * S], isT = new float[B * S], h = new float[B * N];
        long[] act = new long[B], pa = new long[B * W];
        float[] pd = new float[B * W * N];
        int[][] order = new int[B][];
        for (int b = 0; b < B; b++) {
            int[] r = rows.get(b);
            Node nd = layer.get(r[0]);
            int[] ord = new int[S];
            int cnt = 0;
            ord[cnt++] = r[1];
            for (int i = 0; i < nd.n && cnt < S; i++) if (i != r[1] && nd.alive[i]) ord[cnt++] = i;
            order[b] = Arrays.copyOf(ord, cnt);
            for (int k = 0; k < cnt; k++) {
                int i = ord[k];
                SceneEncoding.featurise(new SceneEncoding.Slot(nd.type[i], nd.dist[i], nd.sin[i], nd.cos[i], nd.contact[i]), feat, (b * S + k) * FEAT);
                mask[b * S + k] = 1f;
            }
            isT[b * S] = 1f;
            act[b] = r[2];
            for (int d = 0; d < N; d++) h[b * N + d] = (float) nd.h[d];
            System.arraycopy(nd.hA, 0, pa, b * W, W);
            System.arraycopy(nd.hD, 0, pd, b * W * N, W * N);
        }
        long tb = System.nanoTime();
        nsBuild += tb - tStep;
        lastCalls++;
        float[] geo, con, pres, dh;
        try (NDManager mgr = NDManager.newBaseManager()) {
            NDArray pA = window ? mgr.create(pa, new Shape(B, W)) : mgr.create(pa, new Shape(B));
            NDArray pD = window ? mgr.create(pd, new Shape(B, W, N)) : mgr.create(pd, new Shape(B, N));
            NDList o = predictor.predict(new NDList(mgr.create(feat, new Shape(B, S, FEAT)), mgr.create(mask, new Shape(B, S)),
                    mgr.create(isT, new Shape(B, S)), mgr.create(act), mgr.create(h, new Shape(B, N)), pA, pD));
            geo = o.get(0).toFloatArray(); con = o.get(1).toFloatArray(); pres = o.get(2).toFloatArray(); dh = o.get(3).toFloatArray();
        } catch (ai.djl.translate.TranslateException e) {
            throw new IllegalStateException(e);
        }
        long tm = System.nanoTime();
        nsModel += tm - tb;
        for (int b = 0; b < B; b++) {
            int[] r = rows.get(b);
            Node nd = layer.get(r[0]);
            Node c = nd.copy();
            for (int k = 0; k < order[b].length; k++) {
                int i = order[b][k];
                if (nd.type[i] == SceneEncoding.SELF_TYPE) continue; // self: unchanged
                int g = (b * S + k) * 3;
                c.dist[i] = Math.max(0.0, nd.dist[i] + SceneEncoding.VISION_RANGE * geo[g]);
                double s = nd.sin[i] + geo[g + 1], co = nd.cos[i] + geo[g + 2];
                double norm = Math.max(1e-6, Math.sqrt(s * s + co * co));
                c.sin[i] = s / norm; c.cos[i] = co / norm;
                c.contact[i] = con[b * S + k] > 0.0;          // sigmoid(x) > 0.5
                c.alive[i] = nd.alive[i] && pres[b * S + k] > 0.0;
            }
            double[] k = new double[N];
            for (int d = 0; d < N; d++) { k[d] = dh[b * N + d]; c.h[d] = nd.h[d] + k[d]; }
            c.cum = nd.cum + gamma * value.value(k, nd.h);
            c.first = nd.first;
            c.parent = nd; c.pSlot = r[1]; c.pAct = r[2];
            System.arraycopy(nd.hA, 0, c.hA, 1, W - 1);
            c.hA[0] = r[2];
            System.arraycopy(nd.hD, 0, c.hD, N, (W - 1) * N);
            for (int d = 0; d < N; d++) c.hD[d] = dh[b * N + d];
            out.add(c);
        }
        nsApply += System.nanoTime() - tm;
    }

    @Override
    public void close() {
        try { predictor.close(); } catch (Exception ignored) { }
    }
}
