"""Architecture figure of the scene world model (ml/scene/model.py). Render: rsvg-convert -z 2 architecture.svg -o architecture.png"""
W, H = 1800, 1220
INK, MUTE, LINE = "#1f2933", "#52606d", "#cbd2d9"
BLUE, GREEN, RED, AMBER, GREY = "#2a78d6", "#1baf7a", "#eb6834", "#b7791f", "#eef1f4"
LBLUE, LGREEN, LAMBER, LRED = "#e4eefb", "#e2f3ea", "#fff7e6", "#fdecea"
o = []


def t(x, y, s, size=17, w=400, fill=INK, anchor="start", it=False):
    s = s.replace("&", "&amp;")
    o.append(f'<text x="{x}" y="{y}" font-size="{size}" font-weight="{w}" fill="{fill}" text-anchor="{anchor}"{" font-style=\"italic\"" if it else ""}>{s}</text>')


def r(x, y, w, h, fill="#fff", stroke=LINE, sw=1.5, rx=10, dash=None):
    d = f' stroke-dasharray="{dash}"' if dash else ""
    o.append(f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{rx}" fill="{fill}" stroke="{stroke}" stroke-width="{sw}"{d}/>')


def ln(x1, y1, x2, y2, c=MUTE, sw=2, arrow=True):
    m = ' marker-end="url(#ar)"' if arrow else ""
    o.append(f'<line x1="{x1}" y1="{y1}" x2="{x2}" y2="{y2}" stroke="{c}" stroke-width="{sw}"{m}/>')


o.append(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" width="{W}" height="{H}" font-family="Helvetica, Arial, sans-serif">')
o.append(f'<defs><marker id="ar" markerWidth="10" markerHeight="10" refX="8" refY="5" orient="auto"><path d="M0,0 L10,5 L0,10 z" fill="{MUTE}"/></marker></defs>')
o.append(f'<rect width="{W}" height="{H}" fill="#fff"/>')
t(40, 46, "Scene world model: predict the scene and the drives one cycle ahead", 28, 700)
t(40, 76, "A supervised one-step predictor trained on logged transitions. Not a JEPA (no latent space), not a value function (no reward, no planner).", 16, 400, MUTE)

# ---------------- A. inputs
t(40, 122, "INPUT: what the creature has at cycle t", 16, 700, BLUE)
r(40, 138, 500, 372, "#fff", LINE)
t(58, 166, "Scene: up to 12 object slots, the target first", 17, 700)
cards = [("GREEN apple", "distance 60 · bearing -30° · contact: no", True),
         ("CACTUS", "distance 120 · bearing 80° · contact: no", False),
         ("GRAY apple", "distance 8 · bearing 5° · contact: yes", False)]
for i, (a, b, tg) in enumerate(cards):
    y = 182 + i * 80
    r(58, y, 464, 66, LBLUE if tg else GREY, BLUE if tg else LINE, 3 if tg else 1.5, 8)
    t(74, y + 27, a, 16, 700)
    t(74, y + 51, b, 14, 400, MUTE)
    if tg:
        r(430, y + 12, 78, 26, BLUE, BLUE, 1, 13)
        t(469, y + 30, "target", 14, 700, "#fff", "middle")
t(58, 436, "… and masked padding slots", 14, 400, MUTE, "start", True)
t(58, 468, "11 numbers per slot: type (one-hot of 6), distance near and far,", 13, 400, MUTE)
t(58, 488, "sine and cosine of the bearing, contact flag", 13, 400, MUTE)
r(40, 526, 500, 70, "#fff", LINE)
t(58, 552, "Action a_t, aimed at one slot (one of 7)", 17, 700)
t(58, 578, "APPROACH · AVOID · EAT · ESCAPE · OBSERVE · SLEEP · WANDER", 13, 400, MUTE)
r(40, 606, 500, 70, "#fff", LINE)
t(58, 632, "Drives h_t (4)", 17, 700)
t(58, 658, "hunger · sleep · pain · tedium", 13, 400, MUTE)
r(40, 686, 500, 70, LAMBER, AMBER, 2)
t(58, 712, "Recent past (11): the creature's own memory of the last step", 16, 700)
t(58, 738, "previous act (7) + how the drives just moved, h_t - h_{t-1} (4)", 13, 400, MUTE)

# ---------------- B. network
t(610, 122, "MODEL: 41.8 k parameters", 16, 700, BLUE)
r(610, 138, 560, 372, LBLUE, BLUE, 2)
t(630, 168, "Shared per-slot network", 18, 700)
t(630, 190, "the same weights for every slot", 14, 400, MUTE)
parts = [("slot features", "11"), ("is target", "1"), ("action", "7"), ("drives", "4"), ("mean of others", "12"), ("recent past", "11")]
x0 = 630
widths = [92, 66, 66, 66, 104, 94]
for (a, n), w in zip(parts, widths):
    r(x0, 208, w, 56, "#fff", LINE, 1.5, 6)
    t(x0 + w / 2, 232, a, 12, 400, MUTE, "middle")
    t(x0 + w / 2, 254, n, 16, 700, INK, "middle")
    x0 += w + 6
t(630, 290, "concatenated: 46 numbers", 14, 400, MUTE)
ln(900, 296, 900, 318)
r(660, 322, 480, 52, "#fff", BLUE, 1.5, 8)
t(900, 346, "Linear 46 → 128 · LayerNorm · GELU", 15, 400, INK, "middle")
ln(900, 376, 900, 396)
r(660, 400, 480, 52, "#fff", BLUE, 1.5, 8)
t(900, 424, "Linear 128 → 128 · LayerNorm · GELU", 15, 400, INK, "middle")
ln(900, 454, 900, 474)
t(900, 496, "slot embedding (128 numbers per slot)", 15, 700, INK, "middle")
r(610, 526, 560, 200, LBLUE, BLUE, 2)
t(630, 556, "Drive head", 18, 700)
t(630, 578, "reads the whole scene through the embeddings", 14, 400, MUTE)
for i, (a, w) in enumerate([("target slot embedding (128)", 215), ("mean of all slot embeddings (128)", 235)]):
    xx = 630 + (0 if i == 0 else 221)
    r(xx, 592, w, 40, "#fff", LINE, 1.5, 6)
    t(xx + w / 2, 617, a, 12.5, 400, MUTE, "middle")
for xx, lab in ((630, "action (7)"), (756, "drives (4)"), (882, "recent past (11)")):
    r(xx, 640, 120, 36, "#fff", LINE, 1.5, 6)
    t(xx + 60, 663, lab, 12.5, 400, MUTE, "middle")
t(630, 698, "→ Linear 278 → 64 · GELU · Linear 64 → 4", 14, 400, INK)
t(630, 718, "The head also receives the action, the drives and the recent past directly.", 12.5, 400, MUTE, "start", True)

# arrows A -> B
ln(540, 330, 608, 330)
ln(540, 572, 608, 572)
ln(540, 646, 608, 650)
ln(540, 722, 608, 690)

# ---------------- C. outputs
t(1240, 122, "OUTPUT: the scene at cycle t+1", 16, 700, GREEN)
outs = [("Still a candidate at t+1?", "one yes / no per slot", 138),
        ("New distance and bearing", "change of distance, sine, cosine, per slot", 244),
        ("In contact at t+1?", "one yes / no per slot", 350)]
for a, b, y in outs:
    r(1240, y, 520, 92, LGREEN, GREEN, 2)
    t(1258, y + 36, a, 17, 700)
    t(1258, y + 62, b, 14, 400, MUTE)
    ln(1172, 324, 1238, y + 46)
r(1240, 526, 520, 200, LGREEN, GREEN, 2)
t(1258, 560, "Change of the 4 drives", 17, 700)
t(1258, 586, "h_{t+1} = h_t + predicted change", 14, 400, MUTE)
t(1258, 614, "hunger · sleep · pain · tedium", 14, 400, MUTE)
t(1258, 650, "Objects that were not in the scene at t are never predicted:", 13, 400, MUTE, "start", True)
t(1258, 670, "new objects (respawn, entering view) are outside the model.", 13, 400, MUTE, "start", True)
ln(1172, 626, 1238, 626)

# ---------------- D. loss
t(40, 796, "WHAT WE OPTIMISE: four terms, summed with equal weights, against the logged scene of the next cycle", 16, 700, AMBER)
cols = [("Presence", "binary cross-entropy", "non-self slots", "was the same object still a candidate at t+1?"),
        ("Geometry", "Huber on standardised changes", "slots still present", "change of distance / 150, of sine, of cosine"),
        ("Contact", "binary cross-entropy", "slots still present", "was it in contact at t+1?"),
        ("Drives", "Huber on standardised changes", "every decision", "h at the next cycle minus h now (4 drives)")]
for i, (a, b, c, d) in enumerate(cols):
    x = 40 + i * 432
    r(x, 814, 412, 150, LAMBER, AMBER, 1.5)
    t(x + 16, 846, a, 18, 700)
    t(x + 16, 872, b, 14, 700, MUTE)
    t(x + 16, 898, "computed on: " + c, 13.5, 400, MUTE)
    t(x + 16, 924, "target: " + d, 13.5, 400, INK)
    t(x + 16, 948, "", 12)
r(40, 982, 1720, 98, GREY, LINE, 1.5)
t(58, 1012, "Training data: every decision cycle of a6_collect, trials 1-6 of the three food densities (4.03 M transitions, 1.2 M sampled). Input = the cycle at t as it was logged; target = what the", 14.5, 400, INK)
t(58, 1034, "same objects looked like at t+1 and how the drives changed. Optimiser AdamW, learning rate 1e-3 with one-cycle schedule, batch 1024, 12 epochs.", 14.5, 400, INK)
t(58, 1064, "Evaluation rolls the model 1-3 steps by feeding its own prediction back (scene, act and drive change); training never does (the input is always the true scene and past), so compounding error is not trained.", 14.5, 400, MUTE)
r(40, 1096, 1720, 92, LRED, RED, 1.5)
t(58, 1126, "What it is not", 16, 700)
t(58, 1152, "No reward, value or planning: it predicts consequences, it does not rate them. No latent space or anti-collapse term: the observation is already a short list of resolved features,", 14.5, 400, INK)
t(58, 1174, "so it predicts them directly. A search or a planner would use this model afterwards (design note, docs/plans/jepa-worldmodel-design.md).", 14.5, 400, INK)
o.append('</svg>')
open("docs/figures/a6_scene_model/architecture.svg", "w").write("\n".join(o))
