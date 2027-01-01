FROM python:3.15-slim@sha256:0f67aa500f18586fe4e9bb124c4431661e28e5254fddab76027fc8b8fc751b8a

WORKDIR /app

COPY requirements.txt .

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && pip install --no-cache-dir -r requirements.txt \
    && rm -rf /var/lib/apt/lists/* \
    && useradd -m stock-analyst \
    && mkdir -p /home/stock-analyst/.cache/py-yfinance \
    && chown -R stock-analyst:stock-analyst /home/stock-analyst/.cache

COPY app.py bulkhead.py circuit_breaker.py memory_cache.py metrics.py singleflight.py ./

USER stock-analyst

EXPOSE 8081

CMD ["python", "app.py"]
