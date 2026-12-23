"""Fixture for the Java real-scene parity test (src/test/.../SceneShadowRealScenesTest): real logged decision cycles, with what the Python pipeline
(ml/scene/data.py + the checkpoint) predicts for the act the creature took. The Java side must build the same scene from the same logged perceptions.
Run: PYTHONPATH=. ml/.venv/bin/python -m analysis.diagnostics.a6_java_parity_fixture"""
import json

import numpy as np
import pandas as pd
import torch

from ml.scene import data as D
import ml.scene.model as M
from ml.scene.model import SceneModel, to_batch
from ml.scene.model_window import SceneModelWindow

ROOT, DENS, TRIAL = "ml/data_a6_collect", "mid", 7
OUT = "src/test/resources/models/scene/real_scenes.json"


def load(name):
    ck = torch.load(f"ml/checkpoints/a6_scene_{name}/scene_model.pt", map_location="cpu")
    M.USE_WINDOW = bool(ck.get("window", False))
    m = SceneModelWindow() if M.USE_WINDOW else SceneModel(history=ck.get("history", False))
    m.load_state_dict(ck["state"], strict=False)
    return m.eval(), M.USE_WINDOW


def main():
    base = f"{ROOT}/{DENS}/trial_{TRIAL}"
    steps = pd.read_parquet(f"{base}/decision_steps.parquet")
    per = pd.read_parquet(f"{base}/decision_percepts.parquet")
    d = D.build_trial(ROOT, DENS, TRIAL, window=24)
    N = len(d["action"])
    dup = per.groupby(["creature_key", "cycle"]).apply(lambda g: g["object_key"].duplicated().any(), include_groups=False)
    selfs = per.groupby(["creature_key", "cycle"]).apply(lambda g: (g["object_type"] == "self").any(), include_groups=False)
    cnt = per.groupby(["creature_key", "cycle"]).size()
    rng = np.random.default_rng(0)
    keys = pd.MultiIndex.from_arrays([d["creature"], d["cycle"]])
    flag_dup = np.array([bool(dup.get(k, False)) for k in keys]); flag_self = np.array([bool(selfs.get(k, False)) for k in keys])
    flag_big = np.array([cnt.get(k, 0) >= 8 for k in keys]); flag_new = d["cycle"] < 30
    pick = []
    for f, n in ((flag_dup, 30), (flag_self, 20), (flag_big, 15), (flag_new, 10), (np.ones(N, bool), 25)):
        idx = np.nonzero(f)[0]
        pick += rng.choice(idx, min(n, len(idx)), replace=False).tolist()
    pick = sorted(set(pick))
    models = {n: load(n) for n in ("v3", "v4")}
    ST = steps.set_index(["creature_key", "cycle"])
    PER = {k: g.sort_values("rank") for k, g in per.groupby(["creature_key", "cycle"])}
    rows = []
    for i in pick:
        cr, cy = int(d["creature"][i]), int(d["cycle"][i])
        g = PER[(cr, cy)]
        hist = []
        for lag in range(1, 25):
            if (cr, cy - lag) in ST.index:
                s = ST.loc[(cr, cy - lag)]
                hist.append({"cycle": cy - lag, "action": s["action"], "h": [float(s[f"h_{x}"]) for x in D.DRIVES]})
        s = ST.loc[(cr, cy)]
        tkey = int(d["tkey"][i])
        # the rank of the first perception of the target object (the one the Python scene keeps)
        trank = int(g.index[g["object_key"] == tkey][0]) if False else int(g[g["object_key"] == tkey]["rank"].iloc[0])
        exp = {}
        for name, (m, win) in models.items():
            M.USE_WINDOW = win
            b = to_batch(d, np.array([i]), "cpu")
            feat = M.featurise(b["typ"], b["dist"], b["sin"], b["cos"], b["contact"], b["mask"])
            with torch.no_grad():
                o = m(feat, b["mask"], b["is_target"], b["action"], b["h"], b["prev_action"], b["prev_dh"])
            exp[name] = {"p_present": float(torch.sigmoid(o["present"][0, 0])), "d_dist": float(D.VISION * o["geo"][0, 0, 0]), "d_sin": float(o["geo"][0, 0, 1]),
                         "d_cos": float(o["geo"][0, 0, 2]), "p_contact": float(torch.sigmoid(o["contact"][0, 0])), "dh": [float(x) for x in o["dh"][0]]}
        rows.append({"creature": cr, "cycle": cy, "action": s["action"], "target_rank": trank, "h": [float(s[f"h_{x}"]) for x in D.DRIVES],
                     "perceptions": [{"rank": int(r.rank), "key": int(r.object_key), "type": r.object_type, "distance": float(r.distance), "angle": float(r.angle)} for r in g.itertuples()],
                     "history": hist, "expected": exp, "has_duplicate": bool(flag_dup[i]), "has_self": bool(flag_self[i])})
    json.dump(rows, open(OUT, "w"))
    print(f"{len(rows)} rows ({sum(r['has_duplicate'] for r in rows)} with a duplicated object, {sum(r['has_self'] for r in rows)} with the self slot) -> {OUT}")


if __name__ == "__main__":
    main()
