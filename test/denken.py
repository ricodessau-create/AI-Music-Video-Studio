import json, base64, time, urllib.request, sys
d = json.load(open('test/anfragen.json', encoding='utf-8'))
schema = d['schema']
def ask(messages, n, **extra):
    body = {"messages":messages,"max_tokens":n,"temperature":0.3,"chat_template_kwargs":{"enable_thinking":False},**extra}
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
  ('leer','Zeig mir meine Projekte','projects'),
  ('projekt','In Szene 2 soll der Wolf näher rankommen und es soll schneien','scene'),
  ('videos','Schneide die Pausen raus und mach es hochkant','cut'),
  ('leer','Mach aus meinen Videos ein Musikvideo','answer'),
  ('leer','Merk dir, dass ich schnelle Schnitte mag','remember'),
  ('videos','Ich will ein neues Musikvideo erzeugen: Eine Wikingerin steht am Fjord, singt zum Mond und ein Wolf kommt zu ihr','create'),
  ('videos','Bastel mir was für TikTok daraus, 15 Sekunden','cut'),
  ('videos','Ich will nur Szenen in denen der Hund läuft','cut'),
  ('videos','Mach ein kurzes Video, 20 Sekunden','cut'),
  ('projekt','Mach Szene 4 düsterer, mit Regen','scene'),
  ('projekt','Szene 1 nochmal','redo'),
  ('leer','Erzähl mir einen Witz','answer'),
  ('projekt','Welche Szene ist die schwächste?','answer'),
  ('leer','Schreib mir einen Refrain über die See','answer'),
  ('videos','Schneide alles zusammen','cut'),
  ('leer','Was kannst du alles?','answer'),
  ('leer','Ich hatte heute einen echt miesen Tag','answer'),
  ('leer','Sprich mit meiner Stimme: Hallo Leute, morgen ist Konzert','speak'),
  ('leer','Zeig mir die fertigen Videos','videos'),
  ('leer','Wo trage ich meinen Server ein?','server')]:
    a, t = ask([{"role":"system","content":d['system']},{"role":"user","content":text+d[state]}], 900, response_format={"type":"json_object","schema":schema})
    try: got = json.loads(a)['action']
    except Exception: got = 'KEIN JSON'
    print('ERG', 'ok  ' if got==want else 'FALSCH', f'{t:.0f}s', want, '|', text, '->', a[:700].replace('\n',' '), flush=True)
if len(sys.argv) > 1:
    for p in ['katze.jpg','kaffee.jpg','rakete.jpg']:
        a, t = ask([{"role":"user","content":[{"type":"image_url","image_url":{"url":"data:image/jpeg;base64,"+b64(p)}},{"type":"text","text":d['note']}]}], 20)
        print('ERG NOTE', p, f'{t:.0f}s', a, flush=True)
    a, t = ask([{"role":"user","content":[{"type":"input_audio","input_audio":{"data":b64('satz.wav'),"format":"wav"}},{"type":"text","text":d['mitschrift']}]}], 300)
    print('ERG HOEREN', f'{t:.0f}s', a, flush=True)
    print('ERG ORDNUNG', ask([{"role":"user","content":d['ordnung']}], 60), flush=True)
