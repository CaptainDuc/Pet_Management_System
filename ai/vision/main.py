"""Internal placeholder. Do not accept pet photos until a model is configured."""
from fastapi import FastAPI, HTTPException

app = FastAPI(title="PetCare AI Vision")


@app.get("/health")
@app.get("/")
def read_root():
    return {"status": "disabled", "modelConfigured": False}


@app.post("/analyze")
def analyze_image():
    raise HTTPException(status_code=503, detail="PetCare chưa có mô hình phân tích ảnh.")
