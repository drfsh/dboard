#!/usr/bin/env python3
"""mkvalid.py — writes valid_cases.tsv: correct Persian words a chat word list may lack (names, cities, formal and technical
words, forms with endings). valid.sh types them and shows which would be "corrected" into something else."""
import io

WORDS = """
شیراز اصفهان مشهد تبریز زهرا محمدرضا پیشرفت مسئولیت پژوهشگر کارشناسی نرمافزار برنامهنویس اپلیکیشن اینستاگرام
تلگرام واتساپ گوگل سامسونگ آیفون بلوتوث وایفای ایشالله انشالله ماشاالله دورهمی همکاران همکارانم مدیریتی سازمانی
فرهنگستان امنیتی اقتصادی پیشنهادات نمایندگان مهندسی پزشکی دندانپزشک شهرداری استانداری کارمندان کارفرما قراردادی
بازنشستگی پیمانکار سرمایهگذاری استخراج پایگاهداده الگوریتم رمزنگاری ارزشگذاری هماهنگکننده بخشنامه آییننامه
دستورالعمل صورتجلسه تصمیمگیری گزارشدهی کاربرپسند زیرساخت پشتیبانی پیادهسازی راهاندازی دستهبندی مستندسازی
کتابها کتابهایمان خستهام رفتهبودم دانشجوها سناتورها ایالتهای زخمیها اسپانیاییه ترکیبه چوبیه
""".split()

with io.open("valid_cases.tsv", "w", encoding="utf-8") as f:
    for i, w in enumerate(WORDS):
        f.write("%d\toov\tاین %s\t%s\n" % (i, w, w))
print(len(WORDS), "words")
