FROM python:3.13-slim
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY simulate.py .
ENV PYTHONUNBUFFERED=1
ENTRYPOINT ["python", "simulate.py", "--api", "http://backend:8080"]
CMD ["--drivers", "15", "--riders", "4"]
