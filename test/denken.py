import json, base64, time, urllib.request, sys
d = json.load(open('test/anfragen.json', encoding='utf-8'))
steps = "answer cut create speak voice forget_voice scene redo produce remember learned server projects videos".split()
S = {"type":"string"}; I = {"type":"integer"}
schema = {"type":"object","properties":{"action":{**S,"enum":steps},"say":S,"text":S,"mode":{**S,"enum":["footage","music","shorts"]},"length":I,"format":{**S,"enum":["16:9","9:16","1:1"]},"removePauses":{"type":"boolean"},"count":I,"wish":S,"number":I},"required":["action","say"]}
def ask(messages, n, **extra):
    body = {"messages":messages,"max_tokens":n,"temperature":0.5,"chat_template_kwargs":{"enable_thinking":False},**extra}
    t = time.time()
    r = urllib.request.Request('http://127.0.0.1:8080/v1/chat/completions', json.dumps(body).encode(), {'Content-Type':'application/json'})
    a = json.load(urllib.request.urlopen(r, timeout=900))['choices'][0]['message']['content'].strip()
    return a, time.time()-t
def b64(p): return base64.b64encode(open(p,'rb').read()).decode()
for state, text, want in [
  ('leer','Hey Rico, wie geht es dir? Hast du eine Idee für ein Lied über das Meer?','answer'),
  ('videos','Schneide mir ein 30 Sekunden Video und nimm vor allem die lustigen Szenen mit dem Hund','cut'),
  ('videos','Mach ein Musikvideo im Takt daraus','cut'),
  ('videos','Mach 3 Shorts für TikTok, nimm die spannendsten Stellen','cut'),
  ('projekt','Szene 3 soll nachts am Fjord spielen','scene'),
  ('projekt','Erzeuge Szene 2 bitte nochmal neu','redo'),
  ('projekt','Passt, jetzt das ganze Video erzeugen','produce'),
  ('projekt','Was hältst du vom Drehbuch?','answer'),
  ('leer','Öffne mein Projekt Eure eigne Saat','projects'),
  ('leer','Merk dir, dass ich schnelle Schnitte mag','remember'),
  ('videos','Ich will ein neues Musikvideo erzeugen: Eine Wikingerin steht am Fjord, singt zum Mond und ein Wolf kommt zu ihr','create')]:
    a, t = ask([{"role":"system","content":d['system']},{"role":"user","content":text+d[state]}], 900, response_format={"type":"json_object","schema":schema})
    try: got = json.loads(a)['action']
    except Exception: got = 'KEIN JSON'
    print('ERG', 'ok  ' if got==want else 'FALSCH', f'{t:.0f}s', want, '|', text, '->', a[:600].replace('\n',' '), flush=True)
if len(sys.argv) > 1:
    for p in ['katze.jpg','kaffee.jpg','rakete.jpg']:
        a, t = ask([{"role":"user","content":[{"type":"image_url","image_url":{"url":"data:image/jpeg;base64,"+b64(p)}},{"type":"text","text":d['note']}]}], 20)
        print('ERG NOTE', p, f'{t:.0f}s', a, flush=True)
    a, t = ask([{"role":"user","content":[{"type":"input_audio","input_audio":{"data":b64('satz.wav'),"format":"wav"}},{"type":"text","text":d['mitschrift']}]}], 300)
    print('ERG HOEREN', f'{t:.0f}s', a, flush=True)
    print('ERG ORDNUNG', ask([{"role":"user","content":d['ordnung']}], 60), flush=True)
