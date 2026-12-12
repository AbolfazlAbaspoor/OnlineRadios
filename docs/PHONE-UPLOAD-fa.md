# فرستادن پروژه به GitHub با گوشی

## روش ۱ (ساده‌تر): آپلود zip، و بقیه‌اش خودکار

فقط یک بار آماده‌سازی لازم است.

### آماده‌سازی (یک بار)
1. در مرورگر گوشی وارد github.com شو و repository `AbolfazlAbaspoor/OnlineRadios` را باز کن.
2. **Add file > Create new file**. نام فایل را دقیقاً این بنویس: `.github/workflows/import-zip.yml`
   (وقتی `/` بنویسی GitHub خودش پوشه می‌سازد).
3. محتوای فایل `import-zip.yml` را از داخل zip کپی و اینجا بچسبان. (فایل را در گوشی با یک ویرایشگر متن باز کن، همه را انتخاب و کپی کن.)
4. **Commit changes** بزن.

### هر بار که نسخهٔ جدید داری
1. فایل `OnlineRadiosApp.zip` را همان‌طور که هست (بدون باز کردن) نگه دار.
2. در repository: **Add file > Upload files** را بزن و zip را انتخاب کن. **مهم:** قبل از آپلود، در نوار آدرس یا نام مسیر، پوشه‌ی `incoming` را وارد کن. ساده‌ترین راه: در repository وارد پوشهٔ `incoming` شو (فایل README.txt آنجاست) و همان‌جا Add file > Upload files را بزن.
3. **Commit changes** بزن.
4. تب **Actions** را باز کن: ابتدا «Import project zip» اجرا می‌شود و zip را داخل پروژه باز می‌کند، بعد خودش «Build APK» را شروع می‌کند.
5. وقتی بیلد تمام شد، APK را از همان صفحهٔ بیلد (Artifacts) دانلود کن.

این کار:
- `channels.txt` تو را عوض **نمی‌کند**.
- فایل‌های داخل `.github/workflows` را عوض **نمی‌کند**. اگر من در نسخه‌ای workflow جدید دادم، باید آن فایل را جداگانه به همان روش «Create new file» جایگزین کنی (این محدودیت GitHub است: بدون توکن ویژه، یک Action اجازهٔ تغییر workflow ندارد). من در هر نسخه می‌گویم کدام workflow عوض شده.
- کل پوشهٔ `app` را با نسخهٔ جدید جایگزین می‌کند، پس فایل‌های حذف‌شده هم پاک می‌شوند.

اگر Actions اجازه نداد کامیت کند: Settings > Actions > General > Workflow permissions را روی **Read and write permissions** بگذار.

## روش ۲: Termux (برای وقتی که خودت git را ترجیح می‌دهی)
Termux را از F-Droid نصب کن (نسخهٔ Play Store قدیمی است).
```
pkg install git unzip rsync
git clone https://github.com/AbolfazlAbaspoor/OnlineRadios.git
cd OnlineRadios
unzip -o ~/storage/downloads/OnlineRadiosApp.zip -d /tmp/x
rsync -a --exclude channels.txt /tmp/x/OnlineRadiosApp/ ./
git add -A
git commit -m "Update"
git push
```
برای push باید یک Personal Access Token (fine-grained، فقط همین repository، اجازهٔ Contents: write) به‌جای رمز بدهی. توکن را به هیچ‌کس نده و در چت نفرست.
