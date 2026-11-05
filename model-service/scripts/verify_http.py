"""Exercise the local Vite -> Spring Boot -> FastAPI chain with real MNIST canvas fixtures."""
import io
import json
import os
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
URL = os.environ.get('HDR_API_BASE', "http://127.0.0.1:5173/api").rstrip('/') + '/recognition/predict'


def upload(content, mime="image/png"):
    token = os.environ.get("HDR_API_TOKEN")
    if not token:
        raise SystemExit("请先登录，将本次 token 放入 HDR_API_TOKEN 环境变量后再执行联调验证")
    body = (b'--hdr-boundary\r\nContent-Disposition: form-data; name="file"; filename="digit.png"\r\nContent-Type: '
            + mime.encode() + b'\r\n\r\n' + content + b'\r\n--hdr-boundary--\r\n')
    request = Request(URL, data=body, headers={"Content-Type": "multipart/form-data; boundary=hdr-boundary", "Authorization": "Bearer " + token})
    try:
        with urlopen(request, timeout=20) as response:
            return response.status, json.load(response)
    except HTTPError as error:
        return error.code, json.load(error)


def main():
    results = []
    for digit in (0, 1, 7):
        status, envelope = upload((ROOT / ".runtime" / f"digit-{digit}.png").read_bytes())
        assert status == 200 and envelope["demo"] is False, envelope
        result = envelope["data"]
        assert result["prediction"] == digit, result
        assert len(result["probabilities"]) == 10
        assert all(0 <= p <= 1 for p in result["probabilities"])
        assert abs(sum(result["probabilities"]) - 1) < 1e-5
        results.append({"expected": digit, "prediction": result["prediction"], "confidence": result["confidence"], "modelId": result["modelId"]})
    buffer = io.BytesIO()
    Image.new("RGB", (320, 320), "white").save(buffer, "PNG")
    assert upload(buffer.getvalue())[0] == 400
    assert upload(b"not-a-png")[0] == 400
    assert upload(b"x", "text/plain")[0] == 400
    assert upload(b"x" * (2 * 1024 * 1024 + 1))[0] == 413
    (ROOT / ".runtime/http-verification.json").write_text(json.dumps(results, indent=2), encoding="utf-8")
    print(json.dumps({"predictions": results, "blank": 400, "invalid": 400, "wrongType": 400, "tooLarge": 413}))


if __name__ == "__main__":
    main()
