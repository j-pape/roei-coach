# Offline modelvergelijking: persoonsdetector + top-down pose (rtmlib / ONNX Runtime, CPU).
# Bouwen en draaien: zie docker compose --profile eval-py (lab/compose.yaml) en lab/eval/py/README.md.
FROM python:3.11-slim

# ffmpeg/ffprobe: presentatietijden en het hercoderen van de groottereeks.
# node: alleen om de TypeScript-rekenkern (lab/src/analysis) te draaien voor smoothing, signalen en export (zie finalize.mjs).
RUN apt-get update \
 && apt-get install -y --no-install-recommends ffmpeg ca-certificates fonts-dejavu-core \
 && rm -rf /var/lib/apt/lists/*
COPY --from=node:24-slim /usr/local/bin/node /usr/local/bin/node

WORKDIR /app/eval/py
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt \
 && pip install --no-cache-dir --no-deps rtmlib==0.0.16

# Gewichten komen in een volume (geen git, niet in de image).
ENV ROEI_MODEL_CACHE=/cache \
    PYTHONUNBUFFERED=1 \
    OMP_NUM_THREADS=4
CMD ["python", "-m", "roeipy.run"]
