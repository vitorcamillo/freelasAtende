import gzip
import base64
import hashlib
import io
from pathlib import Path
import subprocess
import tarfile
import tempfile
import unittest


class EntrypointTest(unittest.TestCase):
    def executar(self, pasta, bundle, valor, valido=True, segunda=b"2"):
        script = (Path(__file__).resolve().parents[1] / "docker-entrypoint.sh").read_text()
        funcoes = script[script.index("materialize_secret_file()"):script.index("# Perfil")]
        comando = 'materialize_secret_file ORIGEM arquivo teste'
        if bundle:
            esperado = "auth:" + hashlib.sha256(valor).hexdigest()
            comando = 'materialize_codex_bundle ORIGEM .'
            buf = io.BytesIO()
            with tarfile.open(fileobj=buf, mode="w") as tar:
                for conta, dados in enumerate((valor, segunda), 1):
                    info = tarfile.TarInfo(f"accounts/{conta}/auth.json")
                    info.size = len(dados)
                    tar.addfile(info, io.BytesIO(dados))
            valor = gzip.compress(buf.getvalue(), mtime=0)
        origem = base64.b64encode(valor).decode() if valido else "!!!"
        resultado = subprocess.run(["bash", "-ec", funcoes + comando], cwd=pasta,
                                   env={"ORIGEM": origem}, capture_output=True, timeout=5)
        if valido:
            self.assertEqual(resultado.returncode, 0)
        return esperado if bundle else hashlib.sha256(origem.encode()).hexdigest()

    def test_preserva_e_atualiza_por_origem(self):
        for bundle in (False, True):
            with self.subTest(bundle=bundle), tempfile.TemporaryDirectory() as pasta:
                alvo = Path(pasta, "accounts/1/auth.json" if bundle else "arquivo")
                alvo.parent.mkdir(parents=True, exist_ok=True)
                alvo.write_bytes(b"local")
                marca = Path(str(alvo) + ".origem.sha256")
                esperado = self.executar(pasta, bundle, b"a")
                self.assertEqual(alvo.read_bytes(), b"local")
                self.assertEqual(marca.read_text().strip(), esperado)
                self.assertEqual(marca.stat().st_mode & 0o777, 0o600)
                self.executar(pasta, bundle, b"b")
                self.assertEqual(alvo.read_bytes(), b"b")
                self.assertEqual(alvo.stat().st_mode & 0o777, 0o600)
                alvo.write_bytes(b"renovado")
                self.executar(pasta, bundle, b"b")
                self.executar(pasta, bundle, b"", False)
                self.assertEqual(alvo.read_bytes(), b"renovado")
                alvo.unlink()
                self.executar(pasta, bundle, b"b")
                self.assertEqual(alvo.read_bytes(), b"b")

    def test_bundle_preserva_outra_conta(self):
        with tempfile.TemporaryDirectory() as pasta:
            self.executar(pasta, True, b"a")
            conta = Path(pasta, "accounts/1/auth.json")
            conta.write_bytes(b"renovado")
            self.executar(pasta, True, b"a", segunda=b"nova")
            self.assertEqual(conta.read_bytes(), b"renovado")
            self.assertEqual(Path(pasta, "accounts/2/auth.json").read_bytes(), b"nova")
