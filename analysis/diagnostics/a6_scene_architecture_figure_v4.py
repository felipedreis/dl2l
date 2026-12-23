"""Architecture figure of the window model (v4, ml/scene/model_window.py): the v3 figure script with the recent-past input replaced by a 24-cycle window
read by a small transformer. Render: rsvg-convert -z 1.4 architecture_v4.svg -o architecture_v4.png"""
import re

src = open("analysis/diagnostics/a6_scene_architecture_figure.py").read()
rep = [
    ('"Scene world model: predict the scene and the drives one cycle ahead"', '"Scene world model v4: the creature\'s last 24 cycles as input"'),
    ('"MODEL: 41.8 k parameters"', '"MODEL: 117 k parameters"'),
    ('t(58, 712, "Recent past (11): the creature\'s own memory of the last step", 16, 700)', 't(58, 712, "Recent past: the last 24 cycles of the creature\'s own record", 16, 700)'),
    ('t(58, 738, "previous act (7) + how the drives just moved, h_t - h_{t-1} (4)", 13, 400, MUTE)', 't(58, 738, "per cycle: act (7) + drive change (4) → small transformer → 32", 13, 400, MUTE)'),
    ('("recent past", "11")]', '("recent past", "32")]'),
    ('concatenated: 46 numbers', 'concatenated: 67 numbers'),
    ('Linear 46 → 128', 'Linear 67 → 128'),
    ('"recent past (11)"', '"recent past (32)"'),
    ('Linear 278 → 64', 'Linear 299 → 64'),
    ('docs/figures/a6_scene_model/architecture.svg', 'docs/figures/a6_scene_model/architecture_v4.svg'),
]
for old, new in rep:
    assert old in src, old
    src = src.replace(old, new)
exec(compile(src, "architecture_v4", "exec"))
