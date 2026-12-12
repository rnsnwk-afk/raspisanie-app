"""Собирает файл для Scriptable и кладёт его в «Загрузки» вместе с текстом на случай, если файл не откроется."""
import json, os, shutil
here = os.path.dirname(os.path.abspath(__file__)); out = "/storage/emulated/0/Download"
src = open(here + "/raspisanie.js", encoding="utf-8").read()
d = {"always_run_in_app": False, "icon": {"color": "deep-green", "glyph": "calendar-alt"}, "name": "Расписание", "script": src, "share_sheet_inputs": []}
json.dump(d, open(out + "/Raspisanie.scriptable", "w", encoding="utf-8"), ensure_ascii=False)
shutil.copyfile(here + "/raspisanie.js", out + "/Raspisanie-iPhone.txt")
