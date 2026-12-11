"""Simple, ready-made explanations in English, Kazakh, and Russian.

Used when Gemini is not called (offline, quota exceeded, or cheap tiers were already confident).
Every user ALWAYS receives clear, respectful guidance in their chosen language.
"""
from app.schemas import Risk, ScamType, Tactic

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


def live_call_coaching(risk: Risk, scam_type: ScamType, tactics: list[Tactic]) -> dict[str, str]:
    """Real-time spoken coaching scripts telling an elderly caller what to do and say RIGHT NOW."""
    tset = set(tactics)

    if risk == Risk.low:
        return {
            "action_headline_en": "Listening — no scam signs yet",
            "action_headline_ru": "Слушаю — признаков обмана пока нет",
            "action_headline_kk": "Тыңдап тұрмын — алаяқтық белгісі жоқ",
            "suggested_reply_en": "Keep calm. Never share SMS codes, card numbers, or passwords during any call.",
            "suggested_reply_ru": "Сохраняйте спокойствие. Никогда не диктуйте SMS-коды, данные карты или пароли.",
            "suggested_reply_kk": "Сабыр сақтаңыз. Ешқашан SMS кодты, карта нөмірін немесе құпия сөзді айтпаңыз.",
            "coaching_tip_en": "Keep speakerphone on so Pause. can alert you immediately if they ask for codes or money.",
            "coaching_tip_ru": "Оставьте громкую связь — Pause. сразу предупредит, если попросят код или перевод.",
            "coaching_tip_kk": "Дауыс зорайтқышты қосулы ұстаңыз — код немесе ақша сұраса, Pause. дереу ескертеді.",
        }

    if Tactic.remote_access in tset or scam_type == ScamType.remote_access:
        return {
            "action_headline_en": "STOP — Do NOT install any app",
            "action_headline_ru": "СТОП — НЕ устанавливайте приложения",
            "action_headline_kk": "ТОҚТАҢЫЗ — Ешқандай қосымша орнатпаңыз",
            "suggested_reply_en": "Say: \"I do not install apps on phone calls.\" Then hang up immediately.",
            "suggested_reply_ru": "Скажите: «Я не устанавливаю программы по звонку» — и сразу положите трубку.",
            "suggested_reply_kk": "«Мен қоңырау арқылы қосымша орнатпаймын» деп айтып, тұтқаны бірден қойыңыз.",
            "coaching_tip_en": "Apps like AnyDesk or RustDesk let scammers control your screen and drain Kaspi/Halyk.",
            "coaching_tip_ru": "AnyDesk и RustDesk дают мошенникам полный доступ к вашему телефону и банковским приложениям.",
            "coaching_tip_kk": "AnyDesk немесе RustDesk алаяқтарға телефоныңыз бен банкіңізді басқаруға мүмкіндік береді.",
        }

    if Tactic.otp_request in tset:
        return {
            "action_headline_en": "Do NOT read any SMS code",
            "action_headline_ru": "НЕ диктуйте код из СМС",
            "action_headline_kk": "SMS кодты ЕШҚАШАН айтпаңыз",
            "suggested_reply_en": "Say: \"I never share SMS codes on the phone. I will call the bank myself.\" Then hang up.",
            "suggested_reply_ru": "Скажите: «Я не называю коды из СМС. Я положу трубку и сам(а) позвоню в банк» — и завершите звонок.",
            "suggested_reply_kk": "«Мен SMS кодты телефонмен айтпаймын. Өзім банкке хабарласамын» деп айтып, тұтқаны қойыңыз.",
            "coaching_tip_en": "Real Kaspi, Halyk, eGov, or operator staff NEVER ask you to say an SMS confirmation code.",
            "coaching_tip_ru": "Настоящие сотрудники Kaspi, Halyk, eGov и операторов НИКОГДА не спрашивают код из СМС.",
            "coaching_tip_kk": "Нағыз Kaspi, Halyk, eGov және оператор қызметкерлері SMS кодты ЕШҚАШАН сұрамайды.",
        }

    if Tactic.personal_data_request in tset:
        return {
            "action_headline_en": "Do NOT share card or CVV details",
            "action_headline_ru": "НЕ называйте номер карты, CVV и ИИН",
            "action_headline_kk": "Карта нөмірін, CVV және ЖСН айтпаңыз",
            "suggested_reply_en": "Say: \"I never read card numbers over the phone.\" Hang up and call the number on your card.",
            "suggested_reply_ru": "Скажите: «Я не диктую данные карты по телефону». Положите трубку и перезвоните по номеру на карте.",
            "suggested_reply_kk": "«Мен карта деректерін телефонмен айтпаймын» деңіз. Тұтқаны қойып, картадағы нөмірге шалыңыз.",
            "coaching_tip_en": "Anyone asking for the 3 digits on the back of your card or your password is trying to steal money.",
            "coaching_tip_ru": "Если просят 3 цифры с обратной стороны карты или пароль — это гарантированно мошенники.",
            "coaching_tip_kk": "Картаның артындағы 3 санды немесе құпия сөзді сұраса — бұл анық алаяқтар.",
        }

    if Tactic.emotional_pressure in tset or scam_type == ScamType.relative_in_trouble:
        return {
            "action_headline_en": "Hang up and call your relative directly",
            "action_headline_ru": "Положите трубку и перезвоните родным сами",
            "action_headline_kk": "Тұтқаны қойып, туысыңызға өзіңіз шалыңыз",
            "suggested_reply_en": "Say: \"Wait, I am going to call you back on your regular number.\" Hang up immediately.",
            "suggested_reply_ru": "Скажите: «Подожди, я перезвоню тебе на твой обычный номер» — и сразу положите трубку.",
            "suggested_reply_kk": "«Күте тұр, өзіңнің бұрынғы нөміріңе қайта шаламын» деп, тұтқаны бірден қойыңыз.",
            "coaching_tip_en": "Scammers fake emergencies and use new numbers to make you panic and send money fast.",
            "coaching_tip_ru": "Мошенники пугают аварией или полицией с чужого номера, чтобы вы отправили деньги в панике.",
            "coaching_tip_kk": "Алаяқтар жалған апат немесе полиция туралы айтып, асығыс ақша аудартуға тырысады.",
        }

    if Tactic.payment_request in tset or Tactic.secrecy in tset:
        return {
            "action_headline_en": "Hang up — do NOT transfer money",
            "action_headline_ru": "Положите трубку — НЕ переводите деньги",
            "action_headline_kk": "Тұтқаны қойыңыз — ақша АУДАРМАҢЫЗ",
            "suggested_reply_en": "Say: \"I will check this with my family first.\" Hang up and call a trusted family member.",
            "suggested_reply_ru": "Скажите: «Я сначала посоветуюсь с родными» — и сразу завершите звонок.",
            "suggested_reply_kk": "«Мен алдымен туыстарыммен ақылдасамын» деп айтып, қоңырауды дереу аяқтаңыз.",
            "coaching_tip_en": "There is NO such thing as a 'safe account'. Real banks and police never ask you to keep a call secret.",
            "coaching_tip_ru": "«Безопасного счёта» не существует. Банк и полиция никогда не требуют хранить звонок в тайне.",
            "coaching_tip_kk": "«Қауіпсіз шот» деген болмайды. Банк пен полиция қоңырауды құпия сақтауды талап етпейді.",
        }

    if risk == Risk.medium:
        return {
            "action_headline_en": "Slow down — verify who is calling",
            "action_headline_ru": "Не торопитесь — проверьте звонящего",
            "action_headline_kk": "Асықпаңыз — кім хабарласқанын тексеріңіз",
            "suggested_reply_en": "Say: \"Give me your name and department. I will hang up and call the official number back.\"",
            "suggested_reply_ru": "Скажите: «Я положу трубку и сам(а) перезвоню по официальному номеру».",
            "suggested_reply_kk": "«Мен тұтқаны қойып, ресми нөмірге өзім қайта хабарласамын» деп айтыңыз.",
            "coaching_tip_en": "Urgency or bank/police claims are classic scam openings. Never act while still on the call.",
            "coaching_tip_ru": "Спешка и ссылки на банк или полицию — частый приём мошенников. Ничего не делайте во время звонка.",
            "coaching_tip_kk": "Асықтыру немесе банк/полиция атынан сөйлеу — алаяқтардың жиі тәсілі. Қоңырау кезінде әрекет етпеңіз.",
        }

    return {
        "action_headline_en": "High scam risk — hang up now",
        "action_headline_ru": "Высокий риск обмана — положите трубку",
        "action_headline_kk": "Алаяқтық қаупі жоғары — тұтқаны қойыңыз",
        "suggested_reply_en": "Say: \"I am ending this call now.\" Hang up and call a trusted family member.",
        "suggested_reply_ru": "Скажите: «Я завершаю разговор» — положите трубку и позвоните близким.",
        "suggested_reply_kk": "«Мен сөйлесуді тоқтатамын» деп тұтқаны қойыңыз да, жақындарыңызға хабарласыңыз.",
        "coaching_tip_en": "Multiple scam signs detected in what the caller just said.",
        "coaching_tip_ru": "В словах звонящего обнаружено несколько признаков мошенничества.",
        "coaching_tip_kk": "Қоңырау шалушының сөздерінен бірнеше алаяқтық белгісі анықталды.",
    }
