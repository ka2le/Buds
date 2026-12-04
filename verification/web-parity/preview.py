"""Task-owned Pages-subpath preview and original synthetic RSS fixture. Port 58146."""
from http.server import ThreadingHTTPServer
from pathlib import Path
import importlib.util
m = importlib.util.spec_from_file_location('fixture', Path(__file__).parents[1] / 'tools/fixture_server.py')
fixture = importlib.util.module_from_spec(m)
m.loader.exec_module(fixture)
fixture.HOST = 'http://127.0.0.1:58146'
class Handler(fixture.Handler):
    def end_headers(self):
        self.send_header('Access-Control-Allow-Origin', '*')
        super().end_headers()
    def do_GET(self):
        for prefix, root in [('/Buds/', Path(__file__).parents[2] / 'web'), ('/before/', Path('E:/Codex/Buds-web-publish/web'))]:
            if self.path.startswith(prefix):
                name = self.path[len(prefix):].split('?')[0] or 'index.html'
                path = (root / name).resolve()
                if path.parent != root.resolve() or not path.is_file():
                    return self.send_error(404)
                data = path.read_bytes()
                kind = {'.html':'text/html', '.css':'text/css', '.js':'text/javascript', '.png':'image/png'}.get(path.suffix, 'text/plain')
                self.send_response(200)
                self.send_header('Content-Type', kind)
                self.send_header('Content-Length', str(len(data)))
                self.end_headers()
                self.wfile.write(data)
                return
        super().do_GET()
print('Buds owned preview http://127.0.0.1:58146/Buds/', flush=True)
ThreadingHTTPServer(('127.0.0.1',58146),Handler).serve_forever()
