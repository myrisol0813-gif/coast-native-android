"""Exercise the offline sheet document in a Chromium engine (requires Playwright)."""
import argparse
from pathlib import Path
from zipfile import ZipFile

from playwright.sync_api import sync_playwright


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--chromium", required=True)
    parser.add_argument("--apk", type=Path)
    args = parser.parse_args()
    assets = Path(__file__).resolve().parents[1] / "app/src/main/assets/orbit"
    names = ("deck.html", "coast-deck.css", "coast-motion.css", "coast-deck.js")
    if args.apk:
        with ZipFile(args.apk) as archive:
            html, *parts = [archive.read("assets/orbit/" + n).decode() for n in names]
    else:
        html, *parts = [(assets / n).read_text() for n in names]
    for key, content in zip(("DECK_CSS", "MOTION_CSS", "DECK_JS"), parts):
        html = html.replace("/*" + key + "*/", content)

    with sync_playwright() as runner:
        browser = runner.chromium.launch(executable_path=args.chromium)
        page = browser.new_page(is_mobile=True, viewport={"width": 392, "height": 768})
        errors = []
        page.on("pageerror", lambda error: errors.append(str(error)))
        page.set_content(html)
        for width, height in [(392, 768), (320, 568), (768, 392)]:
            page.set_viewport_size({"width": width, "height": height})
            page.evaluate("() => new Promise(r => requestAnimationFrame(() => requestAnimationFrame(r)))")
            for selector in (".ec-record", ".ec-sticker", ".ec-key", ".ec-lcd", ".ec-exit"):
                box = page.locator(selector).first.bounding_box()
                assert box and box["width"] >= 20 and box["height"] >= 20, (selector, box)
                assert box["x"] >= 0 and box["y"] >= 0, (selector, box)
                assert box["x"] + box["width"] <= width + 1 and box["y"] + box["height"] <= height + 1, (selector, box)
            if width <= height:
                disc = page.locator(".ec-glass").bounding_box()
                keypad = page.locator(".ec-lcd").bounding_box()
                assert keypad["y"] >= disc["y"] + disc["height"]
            page.locator('[data-channel="1"]').click()
            assert page.locator(".ec-label b").inner_text() == "无线电波"
            page.locator('.ec-key[data-do="sticker"]').click()
            page.locator('[data-index="1"]').click()
            assert page.locator(".ec-sticker svg").is_visible()
        assert not errors, errors
        print("ORBIT sheet passed on", browser.version)
        browser.close()


if __name__ == "__main__":
    main()
