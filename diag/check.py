import os, json, urllib.request, time
T=os.environ['T']; B="https://firestore.googleapis.com/v1/projects/dayline-226fb/databases/(default)/documents/users/yGkm2hVTyqTOYtbYp87STmgTDTx2/items"
def get(u):
    r=urllib.request.Request(u, headers={"Authorization":"Bearer "+T}); return json.load(urllib.request.urlopen(r))
docs=[]; tok=""
while True:
    d=get(B+"?pageSize=300"+("&pageToken="+tok if tok else "")); docs+=d.get("documents",[]); tok=d.get("nextPageToken")
    if not tok: break
now=time.time()*1000
print("docs", len(docs))
ids=set()
for x in docs:
    n=x["name"].split("/")[-1]
    if n.startswith("pdone"):
        v=json.loads(x["fields"].get("d",{}).get("stringValue","{}") or "{}")
        if now-v.get("at",0)<3*864e5: print("PDONE", n, v.get("id"), v.get("date"), v.get("at"), x.get("updateTime")); ids.add(v.get("id"))
for x in docs:
    n=x["name"].split("/")[-1]
    if n.startswith("task"):
        v=json.loads(x["fields"].get("d",{}).get("stringValue","{}") or "{}")
        if v.get("id") in ids: print("TASK", v.get("id"), "date", v.get("date"), "time", v.get("time"), "done", v.get("done"), "rep", bool(v.get("repeat")), "upd", x.get("updateTime"), "u", x["fields"].get("u",{}).get("integerValue"))
    if n.startswith("meta%3Aprefs") or n=="meta:prefs":
        v=json.loads(x["fields"].get("d",{}).get("stringValue","{}") or "{}")
d=get("https://firestore.googleapis.com/v1/projects/dayline-226fb/databases/(default)/documents/pushs/yGkm2hVTyqTOYtbYp87STmgTDTx2")
for a in d.get("fields",{}).get("acts",{}).get("arrayValue",{}).get("values",[]):
    f=a["mapValue"]["fields"]; print("ACT", f.get("type",{}).get("stringValue"), f.get("id",{}).get("stringValue"), f.get("at",{}).get("integerValue") or f.get("at",{}).get("doubleValue"))
    tid=f.get("id",{}).get("stringValue")
    for x in docs:
        if x["name"].split("/")[-1].startswith("task"):
            v=json.loads(x["fields"].get("d",{}).get("stringValue","{}") or "{}")
            if v.get("id")==tid: print("  TASK date", v.get("date"), "time", v.get("time"), "done", v.get("done"), "rep", bool(v.get("repeat")), "upd", x.get("updateTime"))
print("== repeating 08:30")
for x in docs:
    if x["name"].split("/")[-1].startswith("task"):
        v=json.loads(x["fields"].get("d",{}).get("stringValue","{}") or "{}")
        if v.get("repeat") and v.get("time")=="08:30": print("R", v.get("id"), v.get("date"), "done", v.get("done"), "doneAt", v.get("doneAt"), "seenAt", v.get("seenAt"), "upd", x.get("updateTime"))
print("acts raw keys", list(d.get("fields",{}).keys()))
