"""Verify stage C through the real Vite -> Spring Boot -> FastAPI chain."""
import io
import json
import os
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request, urlopen

import pyarrow.parquet as pq
from PIL import Image, ImageOps

ROOT = Path(__file__).resolve().parents[1]
BASE = os.environ.get('HDR_API_BASE', "http://127.0.0.1:5173/api").rstrip('/')


def auth_headers():
    token = os.environ.get("HDR_API_TOKEN")
    if not token:
        raise SystemExit("请先登录，将本次 token 放入 HDR_API_TOKEN 环境变量后再执行联调验证")
    return {"Authorization": "Bearer " + token}


def get(path):
    try:
        with urlopen(Request(BASE + path, headers=auth_headers()), timeout=25) as response:
            return response.status, json.load(response)
    except HTTPError as error:
        return error.code, json.load(error)


def main():
    history = json.loads((ROOT / "runs/lenet_mnist/history.json").read_text(encoding="utf-8"))
    status, tasks = get("/training/tasks")
    assert status == 200 and tasks["demo"] is False
    assert any(task['id'] == 'lenet_mnist' for task in tasks['data'])
    status, detail = get("/training/tasks/lenet_mnist")
    assert status == 200 and detail["demo"] is False
    data = detail["data"]
    assert data["epochs"] == history["epoch"]
    for i, row in enumerate(data["metrics"]):
        for actual, source in [("trainLoss", "train_loss"), ("trainAccuracy", "train_acc"),
                               ("testLoss", "test_loss"), ("testAccuracy", "test_acc"), ("learningRate", "lr")]:
            assert row[actual] == history[source][i]
    best = max(history["test_acc"])
    assert data["bestAccuracy"] == best
    assert data["bestEpoch"] == history["epoch"][history["test_acc"].index(best)]
    status, models = get("/models")
    assert status == 200 and models["demo"] is False
    model = next(model for model in models['data'] if model['id'] == 'lenet-mnist-001')
    assert model["active"] and model["accuracy"] == best
    assert len(model["weights"]) == 4
    assert [w["fileName"] for w in model["weights"] if w["active"]] == ["best_model.pth"]
    status, dashboard = get("/dashboard/summary")
    assert status == 200 and dashboard["demo"] is False
    assert dashboard["data"]["modelCount"] == len(models['data']) and dashboard["data"]["trainingTasks"] == len(tasks["data"])
    assert dashboard["data"]["bestAccuracy"] == max(task['bestAccuracy'] for task in tasks['data'] if task['bestAccuracy'] is not None)
    assert "recognitions" not in dashboard["data"]
    assert get("/statistics/summary")[1]["demo"] is True
    assert get("/training/tasks/1")[1]["data"]["id"] == "lenet_mnist"
    assert get("/training/tasks/unknown")[0] == 404
    assert get("/training/tasks/bad.id")[0] == 400
    samples = pq.read_table(ROOT / "data/mnist/test-00000-of-00001.parquet").to_pydict()
    index = samples["label"].index(7)
    with Image.open(io.BytesIO(samples["image"][index]["bytes"])) as image:
        image = ImageOps.invert(image.convert("L")).resize((320, 320))
        buffer = io.BytesIO()
        image.save(buffer, "PNG")
    body = b'--stage-c\r\nContent-Disposition: form-data; name="file"; filename="digit.png"\r\nContent-Type: image/png\r\n\r\n' + buffer.getvalue() + b'\r\n--stage-c--\r\n'
    request = Request(BASE + "/recognition/predict", data=body, headers={**auth_headers(), "Content-Type": "multipart/form-data; boundary=stage-c"})
    with urlopen(request, timeout=20) as response:
        prediction = json.load(response)
    assert prediction["demo"] is False and prediction["data"]["prediction"] == 7
    assert model["id"] == prediction["data"]["modelId"]
    result = {"epochCount": len(data["metrics"]), "bestAccuracy": best, "bestEpoch": data["bestEpoch"],
              "modelCount": len(models["data"]), "activeModel": model["id"], "weightFiles": len(model["weights"]),
              "prediction": prediction["data"]["prediction"], "statisticsDemo": True, "allEpochMetricsMatch": True}
    (ROOT / ".runtime/stage-c-http-result.json").write_text(json.dumps(result, indent=2), encoding="utf-8")
    print(json.dumps(result))


if __name__ == "__main__":
    main()
