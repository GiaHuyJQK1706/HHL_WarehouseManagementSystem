#!/usr/bin/env python3
"""Gửi 2 mail hoàn hàng mẫu (BNH rồi NCC) vào Mailpit để kiểm tra môi trường mail (bước 4.4).

Dùng template thật ở backend/src/main/resources/templates/mail/.
Chạy:  python3 scripts/send-test-mail.py   rồi mở http://localhost:8025
"""
import os
import smtplib
from email.message import EmailMessage
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TPL = ROOT / "backend/src/main/resources/templates/mail"
HOST = os.getenv("MAIL_HOST", "localhost")
PORT = int(os.getenv("MAIL_PORT", "1025"))

data = {
    "orderCode": "DH-261216-00001",
    "receiverName": "BNH Ví Dụ D",
    "receiverAddress": "Số 2 đường Ví Dụ, tỉnh Không Có Thật",
    "supplierName": "NCC Ví Dụ A",
    "supplierAddress": "Số 1 đường Ví Dụ, tỉnh Không Có Thật",
    "failCount": "3",
}


def render(name: str) -> tuple[str, str]:
    text = (TPL / name).read_text(encoding="utf-8")
    for k, v in data.items():
        text = text.replace("{{" + k + "}}", v)
    first, _, body = text.partition("\n")
    return first.removeprefix("Subject:").strip(), body.lstrip("\n")


with smtplib.SMTP(HOST, PORT, timeout=10) as smtp:
    for tpl, to in [("return-receiver.txt", "bnh@example.com"), ("return-supplier.txt", "ncc@example.com")]:
        subject, body = render(tpl)
        msg = EmailMessage()
        msg["From"] = "WMS <no-reply@wms.local>"
        msg["To"] = to
        msg["Subject"] = subject
        msg.set_content(body)
        smtp.send_message(msg)
        print(f"Sent {tpl} -> {to}")
