import base64
import io
import json
import runpy
import sys
import unittest
from unittest.mock import Mock, mock_open, patch


COOKIES = {"sid": "valor-ficticio=="}
LISTA = [{"name": "sid", "value": COOKIES["sid"], "domain": ".WWW.Workana.com"}]
LISTA += [{"name": "outro", "value": "descartar", "domain": dominio}
          for dominio in ("fakeworkana.com", "workana.com.example", "workana.net", None)]
LISTA.append({"name": "sem_dominio", "value": "descartar"})


class TestCookies(unittest.TestCase):
    def converter(self, texto, copiar=True, ferramenta="wl-copy", erro=False):
        args = ["workana_cookies_b64.py", "entrada"] + (["--copy"] if copiar else [])
        saida = io.StringIO()
        with patch.object(sys, "argv", args), patch("sys.stdout", saida), patch("sys.stderr", saida), \
             patch("builtins.open", mock_open(read_data=texto)), patch("shutil.which", return_value=ferramenta), \
             patch("subprocess.run") as executar:
            if erro:
                with self.assertRaises(SystemExit) as falha:
                    runpy.run_module("workana_cookies_b64", run_name="__main__")
                self.assertTrue(falha.exception.code)
                saida.write(str(falha.exception))
            else:
                runpy.run_module("workana_cookies_b64", run_name="__main__")
        self.assertNotIn(COOKIES["sid"], saida.getvalue())
        self.assertNotIn(base64.b64encode(json.dumps(COOKIES, separators=(",", ":")).encode()).decode(),
                         saida.getvalue())
        if erro or not copiar:
            executar.assert_not_called()
        else:
            self.assertEqual(json.loads(base64.b64decode(executar.call_args.kwargs["input"])), COOKIES)

    def test_formatos(self):
        for texto in (json.dumps(COOKIES), "Cookie: sid=valor-ficticio==", json.dumps(LISTA),
                      json.dumps([dict(LISTA[0], domain="workana.com")])):
            with self.subTest():
                self.converter(texto)

    def test_invalidos(self):
        for texto in ("", "invalido", "Cookie: =x", "{}", "null", "[1]", '{"sid":null}', json.dumps(LISTA[1:])):
            with self.subTest():
                self.converter(texto, erro=True)

    def test_sem_copia(self):
        self.converter(json.dumps(COOKIES), copiar=False)

    def test_sem_utilitario(self):
        self.converter(json.dumps(COOKIES), ferramenta=None, erro=True)

    def test_captura(self):
        websocket = Mock()
        ws = websocket.create_connection.return_value
        ws.recv.return_value = json.dumps({"result": {"cookies": LISTA}})
        for erro in (None, "captura", "copia"):
            with self.subTest(erro=erro), patch.dict(sys.modules, websocket=websocket), \
                 patch("subprocess.Popen") as chrome, patch("builtins.input"), patch("builtins.print"), \
                 patch("urllib.request.urlopen", return_value=io.BytesIO(b'{"webSocketDebuggerUrl":"ws://local"}')), \
                 patch("subprocess.run") as copiar:
                ws.recv.side_effect = OSError if erro == "captura" else None
                copiar.side_effect = OSError if erro == "copia" else None
                if erro:
                    with self.assertRaises((OSError, SystemExit)):
                        runpy.run_module("workana_capturar_cookies", run_name="__main__")
                else:
                    runpy.run_module("workana_capturar_cookies", run_name="__main__")
                    self.assertEqual(json.loads(base64.b64decode(copiar.call_args.kwargs["input"])), COOKIES)
                chrome.return_value.terminate.assert_called_once()
