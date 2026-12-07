"""Simple, ready-made explanations in English, Kazakh, and Russian.

Used when Gemini is not called (offline, quota exceeded, or cheap tiers were already confident).
Every user ALWAYS receives clear, respectful guidance in their chosen language.
"""
from app.schemas import Risk, ScamType

ACTIONS = {
    Risk.high: "hang_up_and_call_family",
    Risk.medium: "do_not_pay_check_with_family",
    Risk.low: "looks_safe",
}

# (English, Kazakh, Russian)
SCAM_TEXT: dict[ScamType, tuple[str, str, str]] = {
    ScamType.fake_bank_security: (
        "This looks like a fake bank scam. Real banks never ask for SMS codes, card details, or transfers to a 'safe account'.",
        "Бұл алаяқтар. Банк ешқашан SMS кодты, карта деректерін сұрамайды және «қауіпсіз шот» жоқ.",
        "Это мошенники. Банк никогда не просит SMS-код или данные карты, «безопасного счёта» не бывает.",
    ),
    ScamType.fake_authority: (
        "This looks like a fake police or government scam. Real officers never ask you to transfer money or keep a call secret.",
        "Бұл алаяқтар. Полиция мен ҰҚК ешқашан ақша аударуды немесе құпия сақтауды талап етпейді.",
        "Это мошенники. Полиция и КНБ никогда не просят переводить деньги или хранить звонок в тайне.",
    ),
    ScamType.relative_in_trouble: (
        "Stop and verify. Call your relative back on their usual number before sending any money.",
        "Абай болыңыз! Туысыңыздың ескі нөміріне өзіңіз қоңырау шалып, тексеріңіз. Ақша аудармаңыз.",
        "Осторожно! Перезвоните родственнику на его старый номер и проверьте. Не переводите деньги.",
    ),
    ScamType.social_payment: (
        "This looks like a fake payout scam. Government payouts never require card details, fees, or SMS codes.",
        "Бұл алаяқтық. Мемлекеттік төлемдер үшін карта деректері мен SMS код ешқашан сұралмайды.",
        "Это обман. Для государственных выплат никогда не нужны данные карты и SMS-код.",
    ),
    ScamType.operator_sim: (
        "This looks like a SIM renewal scam. Mobile operators never ask for SMS codes to keep your number active.",
        "Бұл алаяқтар. Ұялы байланыс операторы SIM картаны ұзарту үшін кодты сұрамайды.",
        "Это мошенники. Оператор связи не просит код для продления SIM-карты.",
    ),
    ScamType.marketplace_delivery: (
        "This looks like a fake delivery or payment link. You never need to enter card details or codes to receive money.",
        "Бұл жалған сілтеме. Сатып алушыдан ақша алу үшін карта деректері керек емес.",
        "Это фальшивая ссылка. Чтобы получить деньги от покупателя, данные карты не нужны.",
    ),
    ScamType.account_takeover: (
        "Someone is trying to steal your account. Never share SMS codes or log in through voting links.",
        "Бұл аккаунтыңызды ұрлау әрекеті. Ешкімге SMS кодты жібермеңіз, сілтемеге кірмеңіз.",
        "Это попытка украсть ваш аккаунт. Никому не отправляйте SMS-код и не открывайте ссылку.",
    ),
    ScamType.investment: (
        "This looks like an investment scam. Guaranteed high returns do not exist — do not transfer money.",
        "Бұл алаяқтық. Кепілдендірілген жоғары табыс болмайды. Ақша салмаңыз.",
        "Это обман. Гарантированного высокого дохода не бывает. Не вкладывайте деньги.",
    ),
    ScamType.remote_access: (
        "Dangerous! Do not install AnyDesk, RustDesk, or share your screen — scammers can control your phone and bank apps.",
        "Қауіпті! AnyDesk сияқты қосымшаны орнатпаңыз — алаяқтар телефоныңызды басқарады.",
        "Опасно! Не устанавливайте AnyDesk и похожие приложения — мошенники получат управление телефоном.",
    ),
    ScamType.prize_lottery: (
        "This looks like a fake prize scam. You never have to pay a tax or fee upfront to receive a real prize.",
        "Бұл алаяқтық. Нағыз ұтыс үшін алдын ала салық немесе төлем төлемейді.",
        "Это обман. За настоящий выигрыш не нужно заранее платить налог или комиссию.",
    ),
    ScamType.job_dropper: (
        "Dangerous! Never rent or lend your bank card — criminals use it to launder stolen money, and you face legal liability.",
        "Қауіпті! Картаңызды басқаға бермеңіз — бұл қылмыс, сізді жауапқа тартуы мүмкін.",
        "Опасно! Не передавайте свою карту другим — это преступление, отвечать будете вы.",
    ),
    ScamType.other: (
        "This message has clear scam signs. Do not pay or share codes — check with a trusted family member first.",
        "Бұл хабарлама күдікті. Ешнәрсе төлемеңіз, туыстарыңызбен ақылдасыңыз.",
        "Это сообщение подозрительное. Ничего не платите и посоветуйтесь с родными.",
    ),
}

MEDIUM_TEXT = (
    "Be careful. There are suspicious signs here — check with someone you trust before paying or clicking.",
    "Абай болыңыз. Бұл хабарламада күдікті белгілер бар. Ақша аудармас бұрын туыстарыңызбен ақылдасыңыз.",
    "Будьте осторожны. В сообщении есть подозрительные признаки. Посоветуйтесь с родными, прежде чем платить.",
)
LOW_TEXT = (
    "No scam signs were found. Still, never share SMS codes or card details with strangers.",
    "Қауіпті белгілер табылған жоқ. Бірақ ешкімге SMS кодты айтпаңыз.",
    "Опасных признаков не найдено. Но всё равно никому не говорите SMS-коды.",
)


def explain(risk: Risk, scam_type: ScamType) -> tuple[str, str, str]:
    """Returns (explanation_en, explanation_kk, explanation_ru)."""
    if risk == Risk.low:
        return LOW_TEXT
    if risk == Risk.medium:
        return MEDIUM_TEXT
    return SCAM_TEXT.get(scam_type, SCAM_TEXT[ScamType.other])
