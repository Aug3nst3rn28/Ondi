package my.ondi.domain.capture

/**
 * The wording of payment alerts. Touch 'n Go eWallet, MAE, Samsung Wallet, Google Wallet, myBSN and HSBC are covered from real
 * alerts; other banks from common wording. When one is missed, add its text with the personal details changed to
 * NotificationParserTest, then the word it needs here.
 */
internal object AlertWords {
    private fun ci(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    private val INVISIBLE = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2060-\\u2069\\uFEFF]")
    private val SPACES = Regex("[ \\t\\u00A0\\u2000-\\u200A\\u202F\\u3000]+")

    /** Apps mix in non-breaking spaces, curly quotes and invisible direction marks. */
    fun tidy(s: String): String = s.replace(INVISIBLE, "").replace(SPACES, " ").replace('\u2019', '\'').replace('\u2018', '\'').trim()

    /** Any stretch of one sentence. The full stop in RM5.00 doesn't end it. */
    private const val ON = """(?:[^.\n]|\.\d)"""
    private const val NUM = """(?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d{1,2})?(?![\d%]|\.\d)"""

    /** RM12.50 | RM 1,234.50 | MYR 12 | -RM5.00 | 12.50 MYR | amounting 650. Not "FORM 12", "RM5.123" or the 3 in "BAKERY 3 MYR 65.00". */
    val AMOUNT = ci(
        """(?<![A-Za-z])(?:RM|MYR|马币|馬幣)\s*[:：\-]?\s*($NUM)|(?<![\d.,])($NUM)\s*(?:令吉|(?:RM|MYR)(?![A-Za-z\d]|\s*[:\-]?\s*\d))|\bamounting(?:\s+to)?\s+($NUM)""",
    )
    /** Balances, limits and rewards that stand next to the amount that was paid. */
    val SIDE_BEFORE = ci(
        """(?:\b(?:balance|bal|baki|available|limit|had|save[ds]?|saving|fee|caj|points?|discount|diskaun|earn(?:ed)?|win|won|get|worth|up to|min(?:imum)?|every|cash ?back|voucher|rebate|original(?:ly)?|asal|subtotal|before|sehingga)\b|余额|可用|优惠|赢取|返现)[^.!?\n]{0,14}$|\b(?:limit|had)\b[^.!?\n]{0,30}$|\b(?:from|only|just|above|below|hanya|cuma) ?$""",
    )
    val SIDE_AFTER = ci(
        """^\s*(?:(?!(?:to|at|for|on|with|was|is|has|kepada|di|untuk)\b)[\w']+\s+){0,2}?(?:(?:off|cash ?back|vouchers?|rebates?|discounts?|rewards?|bonus|and above|and below|or more|ke atas|diskaun|baucar|rebat)(?![a-z])|优惠|返现|折扣)""",
    )

    /** Banks start their SMS with the price of receiving it, which is nothing. A friend's "paid you RM20" doesn't. */
    val BANK_SMS = ci("""^\W*RM\s?0(?:\.00)?(?![\d.])""")
    /** "HLB" in "RM0.00 HLB - Your card" and "StanChart" in "RM0.00:StanChart: Transaction". */
    val SMS_BANK = ci("""^\W*RM\s?0(?:\.00)?[\s:.\-]*([A-Za-z][A-Za-z&. ]{1,24}?)\s*[:\-]""")

    val SECURITY = ci("""\b(?:otp|tac|secure\s?code|one[- ]time (?:password|pin|passcode|code)|verification code|kod (?:pengesahan|keselamatan)|authori[sz]ation code|do not share|jangan kongsi)\b|验证码|驗證碼""")
    val APPROVAL = ci(
        """\b(?:tap|click|swipe|slide|ketik)\b$ON{0,40}?\b(?:approve|authori[sz]e|confirm|(?:me)?luluskan|(?:menge)?sahkan)\b|\b(?:to be approved|(?:pending|awaiting|waiting for|needs?) (?:your )?(?:approval|authori[sz]ation|confirmation)|approve (?:this|the|your|a)|did you (?:make|authori[sz]e|perform)|menunggu kelulusan)\b|请批准|待批准|请授权|待授权|请确认""",
    )
    /** "If the payment failed, please call us" doesn't say that it did. */
    val IF = ci("""\b(?:if|in case|jika|sekiranya)\b[^.\n]*|如(?:果|非)?[^。\n]*""")
    val FAILED = ci("""\b(?:failed|unsuccessful|not successful|declined|rejected|cancell?ed|reversed|insufficient|gagal|tidak berjaya|ditolak(?! dari(?:pada)?)|dibatalkan)\b|失败|失敗|未成功|不成功|被拒|已取消|余额不足""")

    val MONEY_IN = ci(
        """\b(?:received|receive|incoming|credited|refund(?:ed)?|cash ?back|earned|you(?:'ve| have) got (?:money|paid|a (?:transfer|payment))|paid you|sent you|diterima|menerima|dikreditkan|bayaran balik)\b""" +
            """|\b(?:payment|bayaran)\b$ON{0,24}?\b(?:received|diterima)\b""" +
            """|\b(?:transferred|sent|paid|dipindahkan|memindahkan|menghantar|membayar)\b$ON{0,60}?\b(?:to you|kepada anda)\b""" +
            """|(?:RM|MYR)\s*[\d.,]+ (?:from|daripada) (?!(?:your|account|acc|a/c|akaun|savings|current|card|kad|e-?wallet|main)\b)""" +
            """|收到|收款|入账|入賬|转入|轉入|存入|退款|返现|(?:向|给|給)(?:你|您)(?:转账|轉賬|付款|支付)""",
    )
    /** Before the amount, these settle it, whatever the sentence with the amount says. */
    val REFUND = ci("""\b(?:refund(?:ed)?|incoming|bayaran balik)\b|退款""")
    val SPEND = ci(
        """\b(?:paid|payment|pay(?:ing)? to|spent|purchased?|debited|deducted|charged|transferred|sent|scan (?:&|and) pay|used? (?:your |the )?(?:credit |debit )?card""" +
            """|bayaran|pembayaran|dibayar|membayar|bayar|pembelian|dipindahkan|memindahkan|ditolak dari(?:pada)?|dicaj|didebit(?:kan)?)\b""" +
            """|支付|付款|已付|付了|消费|消費|扣除|扣款|转账|轉賬|转给|购买|刷卡""",
    )
    /** Ways to pay. An advert names them too, so they need a word that says it's [DONE], or to be what the alert is titled. */
    val WAY_TO_PAY = ci("""\b(?:transfer|transaction|tranx|trxn?|txn|toll|parking|duitnow|qr pay|reload|top[- ]?up|pindahan|transaksi|tol)\b|交易|充值""")
    val DONE = ci("""\b(?:success(?:ful(?:ly)?)?|completed?|confirmed|approved|made|there was|balance|baki|berjaya|selesai|\d{1,2}:\d{2})\b|成功|完成""")
    val REMINDER = ci("""\b(?:due (?:on|date|in|soon)|is due|overdue|reminder|statement is ready|bill is ready|upcoming|will be (?:charged|deducted|debited)|scheduled|pending|unpaid|outstanding|tertunggak|belum dibayar|requested|is requesting|peringatan|tarikh akhir|akan ditolak)\b|到期|逾期|待付|请求付款|将扣""")
    val PROMO = ci("""\b(?:win|voucher|promo|sale|deal|offer|up to|as low as|from only|min(?:imum)? spend|hadiah|diskaun|jimat|sehingga|serendah)\b|% ?off|(?:RM|MYR)\s*\d+(?:\.\d+)? off\b|优惠|抽奖|赢取|折扣|立减""")
    /** Phrases that make it an advert even when it also says "pay" or "spend". */
    val ADVERT = ci("""\b(?:min(?:imum)?\.? spend|spend (?:a )?min|as low as|stand a chance|(?:spend|pay|transfer|scan) .{0,30}(?:and|to|&) (?:get|win|earn|enjoy)|when you (?:pay|spend|transfer|scan)|bila anda|eligible|layak)\b|抽奖|赢取""")
    /** What the sentence with the amount starts with when it tells the user to do something, instead of what was done. */
    val DO_IT = ci("""^\W*(?:pay(?! to\b)|spend (?:RM|MYR|min|at least|more|just)|use|make|complete|buy|get|enjoy|send|try|claim|redeem|convert|settle|win|bayar|guna(?:kan)?|dapatkan|nikmati|jom|beli|tebus|tukar|menangi)\b""")

    // Money that only changes pockets.
    private val RELOAD = ci("""\b(?:reload(?:ed)?|top[- ]?up|topped up|tambah nilai|cash(?:ed)?[- ]?(?:in|out)|withdr(?:ew|awn|awal)|pengeluaran|dikeluarkan)\b|充值|增值|提款|取款""")
    /** Credit for a phone or a game is gone once it's bought, so that reload is spending. */
    private val AIRTIME = ci("""\b(?:prepaid|prabayar|hotlink|maxis|celcom|digi|celcomdigi|u ?mobile|tune ?talk|redone|xox|yes 5g|mobile (?:reload|top[- ]?up)|steam|razer)\b""")
    private const val NOT_HOW = """(?!(?:with|using|via|by|from|dengan|menggunakan|melalui|daripada)\b)"""
    private val TO_EWALLET = ci("""\b(?:to|into|ke|kepada|for) (?:$NOT_HOW[\w&'+.-]+ ){0,6}?(?:tng digital|touch ?'?n'? ?go (?:digital|e-?wallet)|tng e-?wallet|go\+|bigpay|shopeepay wallet|grabpay wallet|boost wallet)""")
    private val CARD_BILL = ci(
        """\b(?:paid|payment|transfer(?:red)?|pembayaran|bayaran|dibayar)\b(?:(?!\b(?:charged|debited|billed|dicaj)\b)$ON){0,60}?\b(?:to|for|kepada|untuk) (?:your |anda )?(?:$NOT_HOW[\w&'-]+ ){0,3}?(?:credit card|kad kredit|visa|master ?card|amex|american express)\b(?!$ON{0,40} (?:at|di) )""" +
            """|\b(?:credit card|kad kredit) (?:bill|repayment)\b""",
    )
    private val OWN_ACCOUNT = ci("""\b(?:transfer(?:red)?|moved|added|dipindahkan)\b$ON{0,60}?\b(?:(?:to|into) your (?:[\w+-]+ ){0,3}?(?:account|acc|a/c|savings|pocket|wallet|goal)|ke(?:pada)? akaun anda)\b""")

    fun isAirtime(about: String): Boolean = RELOAD.containsMatchIn(about) && AIRTIME.containsMatchIn(about)
    fun isOwnMoney(about: String): Boolean = !isAirtime(about) && listOf(RELOAD, TO_EWALLET, CARD_BILL, OWN_ACCOUNT).any { it.containsMatchIn(about) }

    /** "MasterCard Platinum" or "HLB WISE Visa", with the few words around it that tell one card from another. */
    val CARD = ci("""(?:\b(?!(?:at|to|with|your|on|di|and|the|ending)\b)[\w&'-]+ ){0,4}\b(?:visa|master ?card|american express|amex|(?:credit|debit) card|card(?! transaction)|kad|(?:prin|supp) account)\b(?: (?!(?:transaction|ending|at|on|for|has|was|is|no|di|telah|via)\b)[A-Za-z][\w&'-]*){0,3}""")
    val DEBIT = ci("""\bdebit\b""")
    val QR = ci("""\b(?:duitnow qr|qr pay(?:ment)?|scan (?:&|and) pay|qr)\b|扫码""")
    /** What Google Wallet says after the amount. */
    val WITH_CARD = ci("""(?:with|using|via|dengan|menggunakan|使用) ?(.+?)(?: ?[•·*.x]{2,} ?\d{2,4})?\.?""")
    /** Words that only a sentence has, never a shop's name on a slip. */
    val SENTENCE = ci("""\b(?:you|your|paid|spent|payment|purchase|charged|debited|has been|was|anda|dibayar|pembayaran|telah)\b""")
    val SENTENCE_END = Regex("""[.!?。！？](?=\s|$)|[。！？\n]""")
    val REFERENCE = ci("""\b(?:ref(?:erence)?|rujukan|txn|trx|transaction|fpx)\.? ?(?:no|id|number|num)?\.? ?[:#]? ?(?=[A-Z0-9\-]*\d)([A-Z0-9][A-Z0-9\-]{5,39})\b""")
    val LONG_NUMBER = Regex("\\d{3,}")
}

/** Finds who was paid in the words around the amount. */
internal object ShopFinder {
    private fun ci(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    private const val MONTH = """(?:jan(?:uary|uari)?|feb(?:ruary|ruari)?|mac|mar(?:ch)?|apr(?:il)?|mei|may|june?|july?|julai|ogos|aug(?:ust)?|sep(?:t(?:ember)?)?|okt(?:ober)?|oct(?:ober)?|nov(?:ember)?|dis(?:ember)?|dec(?:ember)?)"""
    private const val DAY = """(?:$MONTH|(?:mon|tues?|wed(?:nes)?|thu(?:rs)?|fri|sat(?:ur)?|sun)(?:day)?)"""
    /** Where a name ends. A full stop inside "MR. DIY" or "ST. ROSYAM" is not the end of one. */
    private const val STOP = """(?=\s+(?:on\s+$DAY|via|using|with|for|from|ref|reference|rujukan|was|is|has|have|successful|successfully|berjaya|pada|melalui|menggunakan|dengan|daripada|untuk|sebanyak|telah|ending|your|dated|amount|jumlah|tarikh|of\s+(?:RM|MYR)|(?:card|kad)\s+(?:ending|no))\b""" +
        """|\s+(?:on|at)\s+\d|\s*[\n;|(@，。]|(?<!\b(?:mr|mrs|ms|dr|st|jln|no|hj|co|[a-z]))\.(?=\s|$)|\.\s*(?=(?:view|tap|ref|please|pls|call|if|did|didn|check|contact|thank|your|sila|hubungi)\b)|\.*$|,\s|\s+-\s|\s+(?:RM|MYR)\s*\d)"""

    private val LABEL = ci("""\b(?:merchant|peniaga|recipient|penerima|beneficiary)(?: name)?\s*[:\-]\s*(.+?)$STOP|(?:商家|收款人)\s*[:：]\s*(.+?)(?=[\s，。]|$)""")
    /** "Your Netflix payment of RM54.90". */
    private val YOUR_SHOP = ci("""\byour (?!(?:recent|latest|last|next|first|auto|online|prepaid|monthly|new|scheduled)\b)(.{2,30}?) (?:payment|purchase|subscription|bill|order)\b""")
    private val BOUGHT_FROM = ci("""\b(?:purchased?|bought|pembelian)\b.{0,60}?\b(?:from|daripada)\s+(.+?)$STOP""")
    /** "KEDAI AH SENG: RM8.90 has been deducted from your TNG eWallet." */
    private val SHOP_FIRST = Regex("""^([^\n:]{2,60}): ?(?:RM|MYR) ?[\d.,]+ (?:has been|was|is|telah) """, setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private val BEFORE_NAME = ci("""(?<![\p{L}\p{N}])(?:(to|at|for|kepada|di|ke|untuk)\s*:?\s+|@\s*)""")
    private val NAME = ci("""(?:your\s+)?(.+?)$STOP""")
    private val MALAY = ci("""\b(?:anda|telah|berjaya|bayaran|pembayaran|dibayar|pembelian|transaksi|sebanyak|daripada|kepada)\b""")
    private val CHINESE = listOf(
        Regex("""(?:向|在|给|給)\s*([^，。,\n]{2,60}?)\s*(?:成功)?(?:支付|付款|转账|轉賬|付了|消费|消費|购买|刷卡)"""),
        Regex("""(?:付给|转给|支付给|给|給|至)\s*([^，。,\n]{2,60}?)\s*(?=[，。,\n]|$|(?:RM|MYR))"""),
    )

    private val COMPANY = ci("""\s*(?:\(M\)|\(MALAYSIA\))?\s*\b(?:SDN\b|BERHAD\b|BHD\b|S/B\b).*$""")
    /** Card alerts end the name with where the shop is. */
    private val PLACE = ci(
        """(?:\s+(?:KUALA LUMPUR|PETALING JAYA|SHAH ALAM|SUBANG JAYA|KLANG|PUCHONG|KAJANG|CYBERJAYA|PUTRAJAYA|SEREMBAN|MELAKA|JOHOR BAHRU|IPOH|GEORGE ?TOWN|PULAU PINANG|PENANG|KUANTAN|KOTA KINABALU|KUCHING|ALOR SETAR|KOTA BHARU|KUALA TERENGGANU|SELANGOR))?\s+(?:MYS?|MALAYSIA)$""",
    )
    /** Online banking's gateway, not a shop. The payment's other alert names the shop. */
    private val GATEWAY = ci("""^FPX\b""")
    private val NOT_A_SHOP = ci(
        """^(?:you|anda|akaun|acc(?:oun)?t?|a/c|this|card|kad|credit|debit|visa|master ?card|e-?wallet|duitnow|transaction|transaksi|payment|pembayaran|bayaran|purchase|pembelian|transfer|bills?(?!')|order|pesanan|toll payment|parking payment""" +
            """|the\s+(?:bank|merchant|recipient|app|transaction|payment|amount|number)|HLBB?|PBB|MAE|M2U|Maybank2?u?|CIMB|RHB|UOB|OCBC|HSBC|(?:RM|MYR)\s*\d.*)(?![\w'&])|^(?:ride|trip|delivery|booking|subscription|parcel)$|^\d{1,2}[:.]\d{2}|^\d{1,2}[\s/.-](?:\d{1,2}[\s/.-]|$MONTH\b)|\ba/c\b""",
    )
    /** "to view your receipt". Small letters only, because "Win Win Food" is a shop. */
    private val VERB = Regex("""^(?:view|see|check|get|win|earn|enjoy|claim|verify|approve|complete|confirm|continue|proceed|report|contact|call|avoid|find|know|dispute|lihat|semak)\b""")
    private val TOLL = ci("""\b(?:toll|tol|rfid)\b|过路费""")
    private val PARKING = ci("""\b(?:parking|parkir)\b|停车""")

    fun find(text: String, amount: IntRange): String? {
        LABEL.find(text)?.let { m -> tidy(m.groupValues.drop(1).first { it.isNotEmpty() })?.let { return it } }
        SHOP_FIRST.find(text)?.let { m -> tidy(m.groupValues[1])?.let { return it } }
        // "RM5 to SHOP" is far more common than "payment to SHOP of RM5", so look after the amount first.
        val malay = MALAY.containsMatchIn(text)
        val (after, before) = BEFORE_NAME.findAll(text).filter { malay || it.groupValues[1].lowercase() !in setOf("di", "ke") }.partition { it.range.first > amount.first }
        for (m in after + before) {
            val name = NAME.matchAt(text, m.range.last + 1)?.let { tidy(it.groupValues[1]) } ?: continue
            return if (name.startsWith("toll ") || name.startsWith("parking ")) name.replaceFirstChar(Char::uppercase) else name
        }
        for (r in listOf(YOUR_SHOP, BOUGHT_FROM) + CHINESE) r.find(text)?.let { tidy(it.groupValues[1]) }?.let { return it }
        return when {
            TOLL.containsMatchIn(text) -> "Toll"
            PARKING.containsMatchIn(text) -> "Parking"
            AlertWords.isAirtime(text) -> "Prepaid"
            else -> null
        }
    }

    /** Null when it can't be a shop's name. */
    fun tidy(raw: String): String? {
        fun String.edges() = trim { !it.isLetterOrDigit() }
        val name = raw.edges()
        val short = name.replace(COMPANY, "").replace(PLACE, "").edges().ifEmpty { name }
        return short.takeIf { it.length in 2..60 && it.any(Char::isLetter) && listOf(NOT_A_SHOP, VERB, GATEWAY).none { r -> r.containsMatchIn(it) } }
    }
}
