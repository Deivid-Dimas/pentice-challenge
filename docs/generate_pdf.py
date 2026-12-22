"""Builds docs/Pentice_Booking_Architecture.pdf from architecture.md. Needs: pip install reportlab."""
import re
from pathlib import Path
from xml.sax.saxutils import escape

from reportlab.graphics.shapes import Drawing, Line, Polygon, Rect, String
from reportlab.lib import colors
from reportlab.lib.pagesizes import A4
from reportlab.lib.styles import getSampleStyleSheet
from reportlab.platypus import (CondPageBreak, Paragraph, SimpleDocTemplate, Spacer, Table,
                                TableStyle)

HERE = Path(__file__).parent
INK, FILL = colors.HexColor("#1f3a5f"), colors.HexColor("#eaf1f8")
STYLES = getSampleStyleSheet()


def box(d, x, y, w, h, *lines):
    """Draws a labelled box and returns its geometry."""
    d.add(Rect(x, y, w, h, rx=5, ry=5, fillColor=FILL, strokeColor=INK))
    top = y + h / 2 + (len(lines) - 1) * 5 - 3
    for i, text in enumerate(lines):
        d.add(String(x + w / 2, top - i * 10, text, textAnchor="middle", fillColor=INK,
                     fontName="Helvetica" if i else "Helvetica-Bold", fontSize=8))


def arrow(d, *points, label=None, at=None):
    """Draws a polyline with an arrow head at its last point."""
    for (x1, y1), (x2, y2) in zip(points, points[1:]):
        d.add(Line(x1, y1, x2, y2, strokeColor=INK))
    (x1, y1), (x2, y2) = points[-2], points[-1]
    length = ((x2 - x1) ** 2 + (y2 - y1) ** 2) ** 0.5
    ux, uy = (x2 - x1) / length, (y2 - y1) / length
    bx, by = x2 - 6 * ux, y2 - 6 * uy
    d.add(Polygon([x2, y2, bx - 3 * uy, by + 3 * ux, bx + 3 * uy, by - 3 * ux],
                  fillColor=INK, strokeColor=INK))
    if label:
        d.add(String(at[0], at[1], label, fontSize=7, fillColor=INK, textAnchor="middle"))


def current():
    """Diagram of the MVP."""
    d = Drawing(480, 270)
    box(d, 0, 200, 90, 44, "Client")
    box(d, 180, 200, 120, 44, "REST API", "virtual threads")
    box(d, 380, 200, 100, 44, "Repository", "in-memory index")
    box(d, 380, 100, 100, 44, "NDJSON file", "append-only")
    box(d, 180, 100, 120, 44, "Retry worker", "backoff + jitter")
    box(d, 180, 0, 120, 44, "Simulated channel", "and guest device")
    arrow(d, (90, 222), (180, 222), label="POST / GET", at=(135, 227))
    arrow(d, (300, 222), (380, 222), label="read / write", at=(340, 227))
    arrow(d, (430, 200), (430, 144), label="flush", at=(448, 169))
    arrow(d, (240, 200), (240, 144), label="booking created", at=(202, 169))
    arrow(d, (300, 134), (345, 134), (345, 208), (380, 208), label="state", at=(362, 138))
    arrow(d, (220, 100), (220, 44), label="deliver", at=(200, 69))
    arrow(d, (260, 44), (260, 100), label="ACK", at=(276, 69))
    return d


def target():
    """Diagram of the proposed scaled-out system."""
    d = Drawing(480, 390)
    box(d, 0, 330, 80, 40, "Clients")
    box(d, 130, 330, 100, 40, "API Gateway", "auth, rate limit")
    box(d, 280, 330, 100, 40, "Booking Service", "stateless")
    box(d, 400, 250, 80, 40, "Redis Cluster", "cache, codes")
    box(d, 280, 250, 100, 40, "Distributed DB", "with outbox")
    box(d, 280, 170, 100, 40, "Outbox relay")
    box(d, 130, 170, 100, 40, "Apache Kafka", "by reservationId")
    box(d, 130, 90, 100, 40, "Notification", "and retry workers")
    box(d, 0, 90, 80, 40, "DLQ", "park and replay")
    box(d, 130, 10, 100, 40, "Guest device", "push / email / SMS")
    box(d, 280, 90, 100, 40, "ACK Service")
    box(d, 400, 10, 80, 40, "Observability", "Grafana, Splunk")
    arrow(d, (80, 350), (130, 350))
    arrow(d, (230, 350), (280, 350))
    arrow(d, (330, 330), (330, 290))
    arrow(d, (380, 350), (440, 350), (440, 290))
    arrow(d, (330, 250), (330, 210))
    arrow(d, (280, 190), (230, 190))
    arrow(d, (180, 170), (180, 130))
    arrow(d, (130, 110), (80, 110))
    arrow(d, (180, 90), (180, 50))
    arrow(d, (230, 30), (330, 30), (330, 90), label="ACK", at=(262, 35))
    arrow(d, (380, 110), (392, 110), (392, 262), (380, 262), label="status", at=(410, 190))
    d.add(String(440, 58, "all services send", fontSize=7, textAnchor="middle", fillColor=INK))
    d.add(String(440, 0, "logs and metrics", fontSize=7, textAnchor="middle", fillColor=INK))
    return d


def inline(text):
    """Converts the inline Markdown used in the document."""
    text = re.sub(r"\*\*(.+?)\*\*", r"<b>\1</b>", escape(text))
    return re.sub(r"`(.+?)`", r'<font face="Courier">\1</font>', text)


def table(rows):
    """Builds a two-column table from Markdown rows."""
    cells = [[Paragraph(inline(c.strip()), STYLES["BodyText"]) for c in r.strip("|").split("|")]
             for r in rows if not set(r) <= set("|-: ")]
    t = Table(cells, colWidths=[130, 350], repeatRows=1)
    t.setStyle(TableStyle([("GRID", (0, 0), (-1, -1), 0.5, colors.grey),
                           ("BACKGROUND", (0, 0), (-1, 0), FILL),
                           ("VALIGN", (0, 0), (-1, -1), "TOP")]))
    return t


def build():
    """Renders the Markdown, replacing diagram markers with drawings."""
    story, paragraph, rows = [], [], []

    def flush():
        if paragraph:
            text = " ".join(paragraph)
            bullet = re.match(r"(-|\d+\.) (.*)", text)
            if bullet:
                mark = "\u2022" if bullet[1] == "-" else bullet[1]
                story.append(Paragraph(inline(bullet[2]), STYLES["Bullet"], bulletText=mark))
            else:
                story.append(Paragraph(inline(text), STYLES["BodyText"]))
            paragraph.clear()
        if rows:
            story.extend([Spacer(1, 8), table(rows)])
            rows.clear()

    for line in (HERE / "architecture.md").read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line.startswith("|"):
            rows.append(line)
            continue
        if not line or line.startswith("#") or line.startswith("<!--") or re.match(r"(-|\d+\.) ", line):
            flush()
        if line.startswith("#"):
            level = len(line) - len(line.lstrip("#"))
            if level == 2:
                story.append(CondPageBreak(470 if "Target" in line else 360))
            story.append(Paragraph(inline(line.lstrip("# ")),
                                   STYLES["Title" if level == 1 else "Heading2"]))
        elif line.startswith("<!-- diagram:"):
            drawing = current() if "current" in line else target()
            story.extend([Spacer(1, 10), drawing, Spacer(1, 10)])
        elif line:
            paragraph.append(line)
    flush()
    SimpleDocTemplate(str(HERE / "Pentice_Booking_Architecture.pdf"), pagesize=A4,
                      leftMargin=56, rightMargin=56,
                      title="Booking Confirmation Delivery: Architecture").build(story)


if __name__ == "__main__":
    build()
