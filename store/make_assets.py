"""يولّد أصول صفحة Play الناقصة من نفس هوية التطبيق.

الأيقونة موجودة في التطبيق كـvector (res/drawable/ic_launcher.xml) لكن Play
يريد PNG ‏512×512 والصورة المميزة 1024×500. لا نكبّر شيئاً من لقطة شاشة:
نرسم الأشكال نفسها بالإحداثيات نفسها بمقياس أكبر، فيبقى الشكل حاداً.
"""
import os
from PIL import Image, ImageDraw, ImageFont

try:
    import arabic_reshaper
    from bidi.algorithm import get_display
    HAVE_AR = True
except Exception:  # pragma: no cover
    HAVE_AR = False

GREEN = (15, 61, 62)      # #0F3D3E — نفس fillColor في ic_launcher.xml
AMBER = (242, 180, 65)    # #F2B441
CREAM = (244, 239, 228)

OUT = "store/listing/images"
os.makedirs(OUT, exist_ok=True)


def ar(text):
    """يشكّل العربية ويعكسها لسطر واحد صحيح في الصور."""
    if not HAVE_AR:
        return text
    return get_display(arabic_reshaper.reshape(text))


def font(path, size):
    return ImageFont.truetype(path, size)


BOLD = r"C:\Windows\Fonts\tahomabd.ttf"
REG = r"C:\Windows\Fonts\tahoma.ttf"


def draw_icon(size=512):
    """نفس هندسة ic_launcher.xml مكبّرة: خلفية، كشك، باب، لافتة."""
    img = Image.new("RGB", (size, size), GREEN)
    d = ImageDraw.Draw(img)
    s = size / 108.0  # الـviewBox في الـvector هو 108×108

    def poly(points, color):
        d.polygon([(x * s, y * s) for x, y in points], fill=color)

    # الكشك (كان M54,24 L76,42 L76,84 L32,84 L32,42 Z)
    poly([(54, 24), (76, 42), (76, 84), (32, 84), (32, 42)], AMBER)
    # الباب
    d.rectangle([46 * s, 62 * s, 62 * s, 84 * s], fill=GREEN)
    # اللافتة
    d.rectangle([40 * s, 38 * s, 68 * s, 44 * s], fill=(255, 255, 255))

    path = os.path.join(OUT, "icon-512.png")
    img.save(path, "PNG")
    return path


def draw_feature(width=1024, height=500):
    """الصورة المميزة: الخلفية العميقة + الاسم + السؤال الذي يجيب عنه التطبيق."""
    img = Image.new("RGB", (width, height), GREEN)
    d = ImageDraw.Draw(img)

    # تدرّج خفيف من الأخضر الداكن إلى الأخضر — نفس روح البطاقة في التطبيق.
    for y in range(height):
        t = y / height
        d.line([(0, y), (width, y)], fill=(
            int(GREEN[0] * (1 - t) + 8 * t),
            int(GREEN[1] * (1 - t) + 48 * t),
            int(GREEN[2] * (1 - t) + 50 * t),
        ))

    # الكشك على اليسار (النصف الفارغ من التصميم في RTL).
    cx, cy, k = 150, 250, 2.6
    d.polygon([(cx, cy - 47 * k / 2), (cx + 22 * k / 2, cy - 29 * k / 2),
               (cx + 22 * k / 2, cy + 47 * k / 2), (cx - 22 * k / 2, cy + 47 * k / 2),
               (cx - 22 * k / 2, cy - 29 * k / 2)], fill=AMBER)
    d.rectangle([cx - 8 * k / 2, cy + 25 * k / 2, cx + 8 * k / 2, cy + 47 * k / 2], fill=GREEN)
    d.rectangle([cx - 14 * k / 2, cy - 35 * k / 2, cx + 14 * k / 2, cy - 29 * k / 2],
                fill=(255, 255, 255))

    title = font(BOLD, 74)
    sub = font(REG, 40)

    d.text((620, 168), ar("سوق سانتيبي"), font=title, fill=CREAM, anchor="mm")
    d.text((620, 262), ar("مفتوح الآن؟"), font=font(BOLD, 56), fill=AMBER, anchor="mm")
    d.text((620, 340), ar("الحميز · الدار البيضاء"), font=sub, fill=(200, 214, 205), anchor="mm")

    path = os.path.join(OUT, "feature-graphic-1024x500.png")
    img.save(path, "PNG")
    return path


if __name__ == "__main__":
    print(draw_icon())
    print(draw_feature())
