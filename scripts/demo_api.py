import json
import os
from decimal import Decimal
from urllib.error import HTTPError
from urllib.request import Request, urlopen


ORDERS = "/api/v1/orders"
PRODUCTS = "/api/v1/products/"
PORTS = {"USER": 3001, "PRODUCT": 8000, "ORDER": 8001}


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def request(service, path, *, method="GET", token=None, body=None, request_id=None):
    port = int(os.environ.get(f"{service}_PORT", PORTS[service]))
    headers = {"Accept": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if request_id:
        headers["X-Request-Id"] = request_id
    data = None
    if body is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(body).encode()
    req = Request(f"http://127.0.0.1:{port}{path}", data=data, headers=headers, method=method)
    try:
        response = urlopen(req, timeout=12)
    except HTTPError as error:
        response = error
    with response:
        raw = response.read()
        is_json = "json" in response.headers.get("Content-Type", "")
        payload = json.loads(raw, parse_float=Decimal) if raw and is_json else None
        return response.status, payload, response.headers


def ok(service, path, **kwargs):
    status, body, _ = request(service, path, **kwargs)
    require(status == 200, f"{service} {path}: esperaba HTTP 200 y llegó {status}")
    return body


def login(role):
    password = os.environ.get("TEST_USER_PASSWORD", "LocalTestPassword2026!")
    body = {"identifier": f"prueba_{role}", "password": password}
    result = ok("USER", "/api/v1/auth/login", method="POST", body=body)
    return result["accessToken"]


def catalog_product(token, sku):
    for page in range(1, 101):
        products = ok("PRODUCT", f"{PRODUCTS}?page={page}&limit=100", token=token)
        match = next((product for product in products if product["sku"] == sku), None)
        if match:
            return match
        if len(products) < 100:
            break
    raise RuntimeError(f"El seed de Producto no contiene {sku}")
