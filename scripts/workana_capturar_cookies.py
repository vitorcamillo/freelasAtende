#!/usr/bin/env python3
"""Abre o Chrome real no login do Workana; voce entra (e passa no Cloudflare), aperta Enter
aqui e o script copia o valor de WORKANA_COOKIES_JSON_B64. Perfil salvo em ~/.cache/workana-chrome
(proxima vez ja abre logado). Uso: python3 scripts/workana_capturar_cookies.py"""
import base64, json, os, subprocess, time, urllib.request
from websocket import create_connection

PORTA, PERFIL = 9333, os.path.expanduser("~/.cache/workana-chrome")
chrome = subprocess.Popen(["google-chrome", f"--remote-debugging-port={PORTA}", f"--user-data-dir={PERFIL}",
                           "--no-first-run", "https://www.workana.com/login"], stderr=subprocess.DEVNULL)
input("Faca login no Workana na janela do Chrome e, ja logado, aperte Enter aqui... ")
for _ in range(10):
    try:
        ws_url = json.load(urllib.request.urlopen(f"http://127.0.0.1:{PORTA}/json/version"))["webSocketDebuggerUrl"]
        break
    except OSError:
        time.sleep(1)
ws = create_connection(ws_url, suppress_origin=True)
ws.send(json.dumps({"id": 1, "method": "Storage.getCookies"}))
todos = json.loads(ws.recv())["result"]["cookies"]
ws.close()
cookies = {c["name"]: c["value"] for c in todos if "workana" in c["domain"] and c["value"]}
if not cookies:
    raise SystemExit("Nenhum cookie do Workana; confira se o login terminou e rode de novo.")
valor = base64.b64encode(json.dumps(cookies, separators=(",", ":")).encode()).decode()
subprocess.run(["xclip", "-selection", "clipboard"], input=valor.encode(), check=True)
print(f"{len(cookies)} cookies ({', '.join(sorted(cookies))}).")
print("Valor COPIADO. Cole em WORKANA_COOKIES_JSON_B64 no Coolify e faca o redeploy.")
chrome.terminate()
