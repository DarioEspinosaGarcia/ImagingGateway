FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1

WORKDIR /suite

COPY requirements.txt ./
RUN python -m pip install --no-cache-dir -r requirements.txt

COPY test_xcwado_e2e.py pytest.ini ./

CMD ["python", "-m", "pytest", "-v", "-p", "no:cacheprovider", "test_xcwado_e2e.py"]
