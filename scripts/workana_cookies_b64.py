#!/usr/bin/env python3
"""Gera WORKANA_COOKIES_JSON_B64 de cookies exportados (lista JSON de extensao, {nome: valor}
ou header "Cookie: a=1; b=2"). Uso: python3 scripts/workana_cookies_b64.py cookies.json [--copy]
Saida e segredo: nao compartilhe. Os nomes dos cookies vao para stderr."""
import base64, json, shutil, subprocess, sys

def carregar(texto):
    try:
        dados = json.loads(texto)
    except json.JSONDecodeError:
        pares = (p.split("=", 1) for p in texto.strip().removeprefix("Cookie:").split(";") if "=" in p)
        return {k.strip(): v.strip() for k, v in pares}
    if isinstance(dados, dict):
        return {str(k): str(v) for k, v in dados.items()}
    return {c["name"]: c["value"] for c in dados
            if c.get("name") and c.get("value") and "workana" in c.get("domain", "workana")}

args = [a for a in sys.argv[1:] if a != "--copy"]
if len(args) != 1: sys.exit(__doc__)
cookies = carregar(open(args[0], encoding="utf-8").read())
if not cookies:
    sys.exit("Nenhum cookie do Workana encontrado no arquivo.")
valor = base64.b64encode(json.dumps(cookies, separators=(",", ":")).encode()).decode()
print(f"{len(cookies)} cookies: {', '.join(sorted(cookies))}", file=sys.stderr)
cmd = next((c for c in (["wl-copy"], ["xclip", "-selection", "clipboard"]) if shutil.which(c[0])), None)
if "--copy" in sys.argv and cmd:
    subprocess.run(cmd, input=valor.encode(), check=True)
    print("Copiado. Cole em WORKANA_COOKIES_JSON_B64 no Coolify.", file=sys.stderr)
else:
    print(valor)
