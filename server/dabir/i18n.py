"""Server messages in Persian and English. Errors are {"code", "message"}; clients may show either."""

MESSAGES: dict[str, dict[str, str]] = {
    "bad_credentials": {"fa": "نام کاربری یا رمز عبور اشتباه است.", "en": "Wrong username or password."},
    "rate_limited": {"fa": "تلاش‌ها زیاد بود. کمی بعد دوباره امتحان کنید.", "en": "Too many attempts. Try again later."},
    "locked_out": {"fa": "این حساب به‌خاطر تلاش‌های ناموفق موقتاً قفل شد.", "en": "This account is temporarily locked after failed attempts."},
    "unauthorized": {"fa": "لطفاً دوباره وارد شوید.", "en": "Please sign in again."},
    "forbidden": {"fa": "اجازهٔ این کار را ندارید.", "en": "You are not allowed to do this."},
    "admin_lan_only": {"fa": "پنل مدیریت فقط از شبکهٔ داخلی یا VPN در دسترس است.", "en": "The admin panel is only reachable from the local network or VPN."},
    "must_change_password": {"fa": "اول رمز عبور را عوض کنید.", "en": "Change your password first."},
    "password_too_short": {"fa": "رمز عبور کوتاه است.", "en": "The password is too short."},
    "password_too_weak": {"fa": "رمز عبور باید حرف و عدد داشته باشد.", "en": "The password needs letters and digits."},
    "same_password": {"fa": "رمز جدید باید با رمز فعلی فرق داشته باشد.", "en": "The new password must differ from the current one."},
    "code_invalid": {"fa": "کد جفت‌سازی نامعتبر است یا منقضی شده.", "en": "The pairing code is invalid or expired."},
    "not_found": {"fa": "پیدا نشد.", "en": "Not found."},
    "username_taken": {"fa": "این نام کاربری قبلاً گرفته شده.", "en": "That username is taken."},
    "invalid": {"fa": "ورودی نامعتبر است.", "en": "Invalid input."},
    "last_admin": {"fa": "آخرین مدیر را نمی‌شود حذف یا غیرمدیر کرد.", "en": "The last admin cannot be removed or demoted."},
    "vision_unconfigured": {"fa": "خواندن عکس هنوز فعال نیست. مدیر باید در پنل یک مدل تصویر انتخاب و آزمایش کند.", "en": "Reading photos is not enabled yet. The admin must choose and test a vision model in the panel."},
    "provider_unconfigured": {"fa": "سرویس هوش مصنوعی هنوز تنظیم نشده. مدیر باید کلید API را در پنل وارد کند.", "en": "The AI service is not configured yet. The admin must enter the API key in the panel."},
    "provider_error": {"fa": "سرویس هوش مصنوعی جواب نداد. کمی بعد دوباره امتحان کنید.", "en": "The AI service did not answer. Try again shortly."},
    "nothing_to_undo": {"fa": "چیزی برای برگرداندن نیست.", "en": "Nothing to undo."},
    # Notifications
    "reminder_title": {"fa": "یادآوری", "en": "Reminder"},
    "followup_title": {"fa": "پیگیری", "en": "Follow-up"},
    "followup_body": {"fa": "امروز قرار بود {person}: {title}. پیگیری کنید؟", "en": "{person} promised: {title}. Follow up today?"},
    "brief_title": {"fa": "برنامهٔ امروز", "en": "Today's plan"},
    "review_title": {"fa": "مرور عصر", "en": "Evening review"},
    "done": {"fa": "انجام شد", "en": "Done"},
    "snooze": {"fa": "بعداً", "en": "Snooze"},
}


def t(key: str, lang: str = "fa", **kw) -> str:
    entry = MESSAGES.get(key)
    if not entry:
        return key
    return entry.get(lang, entry["fa"]).format(**kw)
