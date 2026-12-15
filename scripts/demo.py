"""Run against a disposable library instance with its bootstrap admin configured."""

import json
import os
import secrets
from concurrent.futures import ThreadPoolExecutor
from threading import Barrier
from urllib.error import HTTPError
from urllib.request import Request, urlopen

BASE_URL = os.environ.get("LIBRARY_URL", "http://localhost:8080").rstrip("/")


def request(method, path, body=None, token=None):
    data = None if body is None else json.dumps(body).encode()
    headers = {"Content-Type": "application/json"} if data is not None else {}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    call = Request(f"{BASE_URL}/api{path}", data=data, method=method, headers=headers)
    try:
        response = urlopen(call, timeout=10)
    except HTTPError as error:
        response = error
    with response:
        payload = response.read()
        return response.code, json.loads(payload) if payload else None


def expect(result, expected):
    status, payload = result
    if status != expected:
        raise RuntimeError(f"Expected HTTP {expected}, got {status}: {payload}")
    return payload


def login(credentials):
    return expect(request("POST", "/auth/login", credentials), 200)["accessToken"]


def main():
    admin = login({
        "email": os.environ["LIBRARY_ADMIN_EMAIL"],
        "password": os.environ["LIBRARY_ADMIN_PASSWORD"],
    })
    isbn_body = f"978{secrets.randbelow(10**9):09d}"
    checksum = sum(int(digit) * (1 if i % 2 == 0 else 3) for i, digit in enumerate(isbn_body))
    book = expect(request("POST", "/books", {
        "title": "The Last Copy", "author": "Demo Author", "category": "Demo",
        "isbn": isbn_body + str(-checksum % 10), "totalCopies": 1,
    }, admin), 201)
    users = []
    for _ in range(2):
        credentials = {
            "email": f"demo-{secrets.token_hex(8)}@example.test",
            "password": secrets.token_hex(16),
        }
        expect(request("POST", "/auth/register", credentials), 201)
        users.append(login(credentials))

    book_id = book["id"]
    loans = f"/me/loans/{book_id}"
    reservation = f"/me/reservations/{book_id}"
    gate = Barrier(2)

    def borrow(token):
        gate.wait(timeout=5)
        return request("POST", loans, token=token), token

    with ThreadPoolExecutor(max_workers=2) as pool:
        results = sorted(pool.map(borrow, users), key=lambda item: item[0][0])
    success, winner = results[0]
    failure, waiting = results[1]
    loan = expect(success, 201)
    if expect(failure, 409)["code"] != "book_unavailable":
        raise RuntimeError("The losing request did not report unavailable stock")
    print("Concurrent checkout: one loan, one stock conflict.")

    expect(request("PUT", reservation, token=waiting), 200)
    expect(request("POST", f"/me/loans/{loan['id']}/return", token=winner), 200)
    hold = expect(request("GET", reservation, token=waiting), 200)
    if not hold["assigned"] or not hold["expiresAt"]:
        raise RuntimeError("The waiting member did not receive a hold")
    expect(request("POST", loans, token=waiting), 201)
    print("Return assigned the copy to the waiting member, who claimed it.")


if __name__ == "__main__":
    main()
