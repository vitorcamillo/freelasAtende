#!/usr/bin/env python3
"""Valida cookies exportados (lista JSON de extensao, {nome: valor} ou header "Cookie: a=1; b=2").
Uso: python3 scripts/workana_cookies_b64.py cookies.json [--copy]
Com --copy, copia WORKANA_COOKIES_JSON_B64 sem exibir o valor."""
import base64, json, re, shutil, subprocess, sys


def filtrar_cookies(lista):
    return {c["name"]: c["value"] for c in lista
            if isinstance(c, dict) and isinstance(c.get("domain"), str)
            and re.fullmatch(r"\.?([a-z0-9-]+\.)*workana\.com", c["domain"], re.I | re.ASCII)
            and isinstance(c.get("name"), str) and c["name"].strip()
            and isinstance(c.get("value"), str) and c["value"]}


def carregar(texto):
    try:
        dados = json.loads(texto)
    except json.JSONDecodeError:
        texto = texto.strip().removeprefix("Cookie:").rstrip(";")
        if texto.startswith(("{", "[")) or "\n" in texto or "\r" in texto:
            return {}
        dados = {}
        for par in texto.split(";"):
            nome, _, valor = par.partition("=")
            if not nome.strip() or not valor.strip():
                return {}
            dados[nome.strip()] = valor.strip()
    if isinstance(dados, list):
        return filtrar_cookies(dados)
    if isinstance(dados, dict) and all(k.strip() and isinstance(v, str) and v for k, v in dados.items()):
        return dados
    return {}


def main():
    args = [a for a in sys.argv[1:] if a != "--copy"]
    if len(args) != 1:
        sys.exit(__doc__)
    with open(args[0], encoding="utf-8") as arquivo:
        cookies = carregar(arquivo.read())
    if not cookies:
        sys.exit("Nenhum cookie valido do Workana encontrado no arquivo.")
    print(f"{len(cookies)} cookies.", file=sys.stderr)
    if "--copy" not in sys.argv:
        return
    cmd = next((c for c in (["wl-copy"], ["xclip", "-selection", "clipboard"]) if shutil.which(c[0])), None)
    if not cmd:
        sys.exit("Copia indisponivel. Instale wl-copy ou xclip.")
    valor = base64.b64encode(json.dumps(cookies, separators=(",", ":")).encode())
    try:
        subprocess.run(cmd, input=valor, check=True, timeout=10,
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    except (OSError, subprocess.SubprocessError):
        sys.exit("Falha ao copiar os cookies.")
    print("Copiado. Cole em WORKANA_COOKIES_JSON_B64 no Coolify.", file=sys.stderr)


if __name__ == "__main__":
    main()
