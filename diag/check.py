import os, json, urllib.request, time
T=os.environ['T']; B="https://firestore.googleapis.com/v1/projects/dayline-226fb/databases/(default)/documents/users/yGkm2hVTyqTOYtbYp87STmgTDTx2/items"
def get(u):
    r=urllib.request.Request(u, headers={"Authorization":"Bearer "+T}); return json.load(urllib.request.urlopen(r))
docs=[]; tok=""
while True:
    d=get(B+"?pageSize=300"+("&pageToken="+tok if tok else "")); docs+=d.get("documents",[]); tok=d.get("nextPageToken")
    if not tok: break
for x in docs:
    if x["name"].split("/")[-1].startswith("task"):
        v=json.loads(x["fields"].get("d",{}).get("stringValue","{}") or "{}")
        if x["fields"].get("x",{}).get("booleanValue"): continue
        if v.get("date")=="2026-12-18" or (v.get("done") and v.get("doneAt",0)>1797532200000) or (not v.get("done") and v.get("date") and v.get("date")<"2026-12-18"):
            print(v.get("id"), "date", v.get("date"), "time", v.get("time"), "done", v.get("done"), "doneAt", v.get("doneAt"), "orig", bool(v.get("orig")), "rep", bool(v.get("repeat")), "fu", (v.get("fu") or {}).get("at"), "upd", x.get("updateTime"))
