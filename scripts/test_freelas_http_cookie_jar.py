#!/usr/bin/env python3
"""Testes da gravacao atomica do cookie jar de scripts/freelas_http.py.

Sem rede e sem curl_cffi: o modulo e importado por caminho de arquivo e o
import de curl_cffi e preguicoso (dentro de main()).
"""
import importlib.util
import json
import os
import stat
from pathlib import Path

import pytest

_SCRIPT = Path(__file__).resolve().parent / "freelas_http.py"


@pytest.fixture()
def frelas_http():
    spec = importlib.util.spec_from_file_location("freelas_http", _SCRIPT)
    modulo = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(modulo)
    return modulo


def test_grava_json_valido_com_cookies(frelas_http, tmp_path):
    destino = tmp_path / "cookies.json"
    cookies = {"freelancer_live_session": "abc", "XSRF-TOKEN": "xyz", "cf_clearance": "12"}

    frelas_http.salvar_cookie_jar(str(destino), cookies)

    assert json.loads(destino.read_text(encoding="utf-8")) == cookies


def test_nao_deixa_arquivo_temporario_sobrando(frelas_http, tmp_path):
    destino = tmp_path / "cookies.json"

    frelas_http.salvar_cookie_jar(str(destino), {"session": "1"})

    sobras = [p.name for p in tmp_path.iterdir() if p.name != "cookies.json"]
    assert sobras == []


def test_preserva_modo_0600_do_original(frelas_http, tmp_path):
    destino = tmp_path / "cookies.json"
    destino.write_text('{"antigo": "1"}', encoding="utf-8")
    os.chmod(destino, 0o600)

    frelas_http.salvar_cookie_jar(str(destino), {"novo": "2"})

    assert stat.S_IMODE(destino.stat().st_mode) == 0o600
    assert json.loads(destino.read_text(encoding="utf-8")) == {"novo": "2"}


def test_apaga_temporario_se_a_escrita_falha(frelas_http, tmp_path, monkeypatch):
    destino = tmp_path / "cookies.json"

    def replace_quebrado(src, dst):
        raise OSError("rename simulado falhou")

    monkeypatch.setattr(frelas_http.os, "replace", replace_quebrado)

    with pytest.raises(OSError):
        frelas_http.salvar_cookie_jar(str(destino), {"session": "1"})

    assert list(tmp_path.iterdir()) == []


def test_novo_arquivo_nasce_com_modo_0600(frelas_http, tmp_path):
    destino = tmp_path / "cookies.json"

    frelas_http.salvar_cookie_jar(str(destino), {"session": "1"})

    assert stat.S_IMODE(destino.stat().st_mode) == 0o600


@pytest.mark.parametrize("falha", [False, True])
def test_post_com_rotacao_em_outro_dominio(frelas_http, tmp_path, monkeypatch, capsys, falha):
    import io
    import sys
    from types import SimpleNamespace
    from unittest.mock import Mock

    destino = tmp_path / "jar"
    destino.write_text('{"s":"a"}')
    destino.chmod(0o644)
    curl = Mock()
    session = curl.requests.Session.return_value
    session.cookies.jar = [
        SimpleNamespace(name="s", value="a", domain=".example.org", path="/"),
        SimpleNamespace(name="s", value="b", domain="www.example.org", path="/"),
    ]
    session.cookies.get.side_effect = ValueError()
    session.post.return_value = SimpleNamespace(status_code=201, url="https://www.example.org", content=b"ok",
                                                headers={"location": "/login"})
    monkeypatch.setitem(sys.modules, "curl_cffi", curl)
    monkeypatch.setattr(sys, "stdin", SimpleNamespace(buffer=io.BytesIO()))
    monkeypatch.setattr(sys, "argv", ["http", "--method", "POST", "--url", "https://www.example.org",
                                      "--cookie-domain", ".example.org", "--cookie-file", str(destino),
                                      "--cookie-jar-out", str(destino)])
    if falha:
        monkeypatch.setattr(frelas_http, "salvar_cookie_jar", Mock(side_effect=OSError("privado")))
    assert frelas_http.main() == 0
    saida = capsys.readouterr()
    assert json.loads(saida.out)["status"] == 201
    assert json.loads(saida.out)["location"] == "/login"
    if falha:
        assert saida.err and "privado" not in saida.err
    else:
        assert json.loads(destino.read_text()) == {"s": "b"}
        assert stat.S_IMODE(destino.stat().st_mode) == 0o600


@pytest.mark.parametrize("codigo,extra,antes", [
    (7, ["--no-redirect"], True), (6, ["--no-redirect"], True), (28, ["--no-redirect"], False),
    (56, ["--no-redirect"], False), (None, ["--no-redirect"], False), (7, [], False),
])
def test_erro_diz_se_o_pedido_chegou_a_sair(frelas_http, tmp_path, monkeypatch, capsys, codigo, extra, antes):
    import io
    import sys
    from types import SimpleNamespace
    from unittest.mock import Mock

    erro = OSError("detalhe privado")
    erro.code = codigo
    cookies = tmp_path / "jar"
    cookies.write_text("{}")
    curl = Mock()
    curl.requests.Session.return_value.post.side_effect = erro
    monkeypatch.setitem(sys.modules, "curl_cffi", curl)
    monkeypatch.setattr(sys, "stdin", SimpleNamespace(buffer=io.BytesIO()))
    monkeypatch.setattr(sys, "argv", ["http", "--method", "POST", "--url", "https://www.example.org",
                                      "--cookie-file", str(cookies), *extra])

    assert frelas_http.main() == 2
    saida = capsys.readouterr().out
    assert json.loads(saida)["antes_do_envio"] is antes
    assert "privado" not in saida
