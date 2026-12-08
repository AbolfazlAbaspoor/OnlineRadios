"""Adds an approved radio suggestion (a GitHub issue) to channels.txt.

Run by .github/workflows/add-radio.yml. The issue text comes in the ISSUE_BODY environment
variable. Writes "status" (added or rejected) and "message" into the folder RESULT_DIR.
Everything is checked strictly, because anybody can write an issue.
"""
import os
import re

body = os.environ.get("ISSUE_BODY", "")
result_dir = os.environ["RESULT_DIR"]


def finish(status, message):
    with open(os.path.join(result_dir, "status"), "w", encoding="utf-8") as f:
        f.write(status)
    with open(os.path.join(result_dir, "message"), "w", encoding="utf-8") as f:
        f.write(message)
    raise SystemExit(0)


def field(label):
    m = re.search(r"###\s*" + re.escape(label) + r"\s*\n+(.*?)(?=\n###|\Z)", body, re.S)
    value = m.group(1).strip() if m else ""
    value = re.sub(r"\s+", " ", value).strip()
    return "" if value == "_No response_" else value


name = field("Radio name")
link = field("Stream link")
language = field("Language")
category = field("Category")

if not name or len(name) > 60 or "|" in name or name.startswith("#"):
    finish("rejected", "Not added: the radio name is missing, too long, or has a | or # in it.")
if not re.fullmatch(r"https?://[^\s|]+", link) or len(link) > 300:
    finish("rejected", "Not added: the stream link must start with http:// or https:// and have no spaces.")
for value in (language, category):
    if len(value) > 30 or "|" in value or value.startswith("#"):
        finish("rejected", "Not added: the language or category is too long or has a | or # in it.")

with open("channels.txt", encoding="utf-8") as f:
    text = f.read()
if link in text:
    finish("rejected", "Not added: this link is already in the list.")

parts = [name, link, language, category]
while parts and not parts[-1]:
    parts.pop()
line = " | ".join(parts)

if text and not text.endswith("\n"):
    text += "\n"
with open("channels.txt", "w", encoding="utf-8") as f:
    f.write(text + line + "\n")

finish("added", "Added to channels.txt:\n\n    " + line + "\n\nThe app gets it the next time it updates the list.")
