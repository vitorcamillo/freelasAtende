#!/usr/bin/env python3
import argparse
import base64
import json
import os
import sys
import tempfile
from urllib.parse import urlsplit


def _chrome_major() -> str:
    """Major do Chrome/Chromium instalado (client hints tem que casar com o UA)."""
    import re
    import subprocess

    for binario in ("/usr/bin/google-chrome", "/usr/bin/chromium"):
        try:
            saida = subprocess.check_output([binario, "--version"], text=True, timeout=10)
            m = re.search(r"(\d+)\.", saida)
            if m:
                return m.group(1)
        except Exception:
            continue
    return "153"


MAJOR = _chrome_major()
CHROME_CLIENT_HINTS = {
    "sec-ch-ua": f'"Google Chrome";v="{MAJOR}", "Chromium";v="{MAJOR}", "Not?A_Brand";v="24"',
    "sec-ch-ua-mobile": "?0",
    "sec-ch-ua-platform": '"Linux"',
}


def salvar_cookie_jar(caminho, cookies):
    """Grava o cookie jar atomicamente: tmp no mesmo diretorio, fsync e rename.

    O Laravel do Freelancer.com.br rotaciona a sessao a cada resposta; uma
    escrita truncada (kill no meio ou dois processos simultaneos) perde a
    sessao inteira.
    """
    diretorio = os.path.dirname(os.path.abspath(caminho)) or "."
    fd, tmp = tempfile.mkstemp(dir=diretorio, prefix=".cookie-jar-", suffix=".tmp")
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as fh:
            json.dump(cookies, fh, ensure_ascii=False)
            fh.flush()
            os.fsync(fh.fileno())
        os.chmod(tmp, 0o600)
        os.replace(tmp, caminho)
    except Exception:
        try:
            os.unlink(tmp)
        except OSError:
            pass
        raise


# Codigos do curl que so ocorrem antes de o pedido sair: DNS, conexao e handshake TLS.
CURL_ANTES_DO_ENVIO = {5, 6, 7, 35}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--method", required=True)
    parser.add_argument("--url", required=True)
    parser.add_argument("--cookie-file", default="data/cookies.json")
    parser.add_argument(
        "--cookie-domain",
        default="www.99freelas.com.br",
        help="Dominio usado para registrar os cookies na sessao.",
    )
    parser.add_argument(
        "--cookie-jar-out",
        default="",
        help="Se definido, regrava o arquivo de cookies com os valores rotacionados pelo servidor.",
    )
    parser.add_argument("--referer", default="")
    parser.add_argument("--accept", default="text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
    parser.add_argument("--content-type", default="")
    parser.add_argument("--impersonate", default="chrome124")
    parser.add_argument("--user-agent", default="")
    parser.add_argument("--no-redirect", action="store_true")
    args = parser.parse_args()

    # Import preguicoso: o modulo precisa poder ser importado (ex.: testes)
    # sem curl_cffi instalado e sem rede.
    from curl_cffi import requests

    pedido_emitido = False
    # Seguindo redirect, a falha de conexao pode ser do salto seguinte, com o POST ja recebido.
    codigo_conclusivo = args.no_redirect or args.method.upper() == "GET"
    try:
        with open(args.cookie_file, "r", encoding="utf-8") as fh:
            cookies = json.load(fh)

        session = requests.Session(impersonate=args.impersonate)
        for name, value in cookies.items():
            session.cookies.set(name, value, domain=args.cookie_domain, path="/")

        headers = {
            "Accept": args.accept,
            "Accept-Language": "pt-BR,pt;q=0.9,en;q=0.8",
            "Sec-Fetch-Site": "same-origin",
        }
        headers.update(CHROME_CLIENT_HINTS)
        if args.user_agent:
            headers["User-Agent"] = args.user_agent
        if args.referer:
            headers["Referer"] = args.referer

        method = args.method.upper()
        data = sys.stdin.buffer.read()
        allow_redirects = not args.no_redirect
        pedido_emitido = True
        if method == "GET":
            headers.update({
                "Upgrade-Insecure-Requests": "1",
                "Sec-Fetch-Dest": "document",
                "Sec-Fetch-Mode": "navigate",
                "Sec-Fetch-User": "?1",
            })
            response = session.get(
                args.url, headers=headers, timeout=30, allow_redirects=allow_redirects
            )
        elif method == "POST":
            headers.update({
                "X-Requested-With": "XMLHttpRequest",
                "Sec-Fetch-Dest": "empty",
                "Sec-Fetch-Mode": "cors",
            })
            if args.content_type:
                headers["Content-Type"] = args.content_type
            response = session.post(
                args.url, headers=headers, data=data, timeout=30, allow_redirects=allow_redirects
            )
        elif method == "POSTFORM":
            # Envio de formulario navegado (ex.: "Estou interessado"): o servidor
            # responde com redirect de volta para a pagina do projeto.
            headers.update({
                "Upgrade-Insecure-Requests": "1",
                "Sec-Fetch-Dest": "document",
                "Sec-Fetch-Mode": "navigate",
                "Sec-Fetch-User": "?1",
                "Content-Type": args.content_type or "application/x-www-form-urlencoded",
            })
            response = session.post(
                args.url, headers=headers, data=data, timeout=30, allow_redirects=allow_redirects
            )
        else:
            raise ValueError(f"Metodo nao suportado: {method}")

        if args.cookie_jar_out:
            # O Laravel do Freelancer.com.br ROTACIONA o cookie de sessao a cada
            # resposta. Sem regravar, a sessao morre no Max-Age original (30 min)
            # e o sistema volta a pedir login manual.
            try:
                atualizados = dict(cookies)
                # Host do pedido, nao o --cookie-domain: cookie so de "www" tambem e da sessao.
                host = (urlsplit(args.url).hostname or "").lower()
                caminho = urlsplit(args.url).path or "/"
                for cookie in session.cookies.jar:
                    dominio = cookie.domain.lstrip(".").lower()
                    if dominio and host != dominio and not host.endswith("." + dominio):
                        continue
                    raiz = (cookie.path or "/").rstrip("/") + "/"
                    if caminho != cookie.path and not caminho.startswith(raiz):
                        continue
                    if cookie.value and cookie.value != cookies.get(cookie.name):
                        atualizados[cookie.name] = cookie.value
                if atualizados != cookies:
                    salvar_cookie_jar(args.cookie_jar_out, atualizados)
            except Exception:
                print("Falha ao persistir cookies da resposta.", file=sys.stderr)

        body = response.content or b""
        print(json.dumps({
            "status": response.status_code,
            "url": str(response.url),
            "location": response.headers.get("location") or "",
            "body_base64": base64.b64encode(body).decode("ascii"),
        }))
        return 0
    except Exception as exc:
        print(json.dumps({
            "status": 0,
            "error": type(exc).__name__,
            "antes_do_envio": not pedido_emitido or (
                codigo_conclusivo and getattr(exc, "code", None) in CURL_ANTES_DO_ENVIO
            ),
            "body_base64": "",
        }))
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
