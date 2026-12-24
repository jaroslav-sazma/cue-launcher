package app.cue.launcher.data.reader.text

// HTML's character references, as feeds use them. The phone's XML parser in its relaxed mode leaves
// an entity it does not know (&nbsp;) in the text as it stands, so every title and summary passes
// here. The named set is HTML 4's whole and the letters of HTML 5 that Central European sites write;
// a name outside it stays as written rather than being guessed at. Only references closed by a
// semicolon count.
object HtmlEntities {

    fun decode(text: String): String {
        if ('&' !in text) return text
        val out = StringBuilder(text.length)
        var index = 0
        while (index < text.length) {
            val amp = text.indexOf('&', index)
            if (amp < 0) {
                out.append(text, index, text.length)
                break
            }
            out.append(text, index, amp)
            val semi = semicolonAfter(text, amp)
            val decoded = semi?.let { reference(text.substring(amp + 1, it)) }
            if (semi != null && decoded != null) {
                out.append(decoded)
                index = semi + 1
            } else {
                out.append('&')
                index = amp + 1
            }
        }
        return out.toString()
    }

    // Looked for only as far as a reference can reach: a search to the end of the text, for each of
    // thousands of bare '&', would make a long text quadratic.
    private fun semicolonAfter(text: String, amp: Int): Int? {
        val last = minOf(text.lastIndex, amp + MAX_REFERENCE)
        for (index in amp + 1..last) {
            if (text[index] == ';') return index.takeIf { it >= amp + 2 }
        }
        return null
    }

    private fun reference(name: String): String? = if (name.startsWith('#')) {
        val number = if (name.length > 1 && (name[1] == 'x' || name[1] == 'X')) {
            name.substring(2).takeIf { HEX.matches(it) }?.toLongOrNull(HEX_RADIX)
        } else {
            name.substring(1).takeIf { DECIMAL.matches(it) }?.toLongOrNull()
        }
        number?.let(::codePoint)
    } else {
        NAMED[name]?.let { String(Character.toChars(it)) }
    }

    // The replacements HTML itself makes: what cannot be a character becomes U+FFFD, and the C1 range
    // reads as windows-1252, which is what the sites that write &#150; meant.
    private fun codePoint(value: Long): String {
        val mapped = when {
            value in C1_START..C1_END -> WINDOWS_1252_C1[(value - C1_START).toInt()].toLong()
            else -> value
        }
        val valid = mapped in 1..Character.MAX_CODE_POINT.toLong() &&
            mapped !in Character.MIN_SURROGATE.code.toLong()..Character.MAX_SURROGATE.code.toLong()
        return if (valid) String(Character.toChars(mapped.toInt())) else REPLACEMENT
    }

    private const val MAX_REFERENCE = 33

    private const val HEX_RADIX = 16

    private const val C1_START = 0x80L

    private const val C1_END = 0x9FL

    private const val REPLACEMENT = "�"

    private val HEX = Regex("""[0-9A-Fa-f]{1,8}""")

    private val DECIMAL = Regex("""\d{1,10}""")

    private val WINDOWS_1252_C1 = intArrayOf(
        0x20AC, 0xFFFD, 0x201A, 0x0192, 0x201E, 0x2026, 0x2020, 0x2021,
        0x02C6, 0x2030, 0x0160, 0x2039, 0x0152, 0xFFFD, 0x017D, 0xFFFD,
        0xFFFD, 0x2018, 0x2019, 0x201C, 0x201D, 0x2022, 0x2013, 0x2014,
        0x02DC, 0x2122, 0x0161, 0x203A, 0x0153, 0xFFFD, 0x017E, 0x0178,
    )

    private val NAMED: Map<String, Int> by lazy {
        TABLE.joinToString("").split(',').filter { it.isNotEmpty() }.associate { pair ->
            pair.substringBefore(':') to pair.substringAfter(':').toInt(HEX_RADIX)
        }
    }

    private val TABLE = listOf(
        "AElig:c6,Aacute:c1,Abreve:102,Acirc:c2,Agrave:c0,Alpha:391,Amacr:100,Aogon:104,Aring:c5,",
        "Atilde:c3,Auml:c4,Beta:392,Cacute:106,Ccaron:10c,Ccedil:c7,Chi:3a7,Dagger:2021,Dcaron:10e,",
        "Delta:394,ETH:d0,Eacute:c9,Ecaron:11a,Ecirc:ca,Egrave:c8,Emacr:112,Eogon:118,Epsilon:395,Eta:397,",
        "Euml:cb,Gamma:393,Gbreve:11e,Hat:5e,Iacute:cd,Icirc:ce,Idot:130,Igrave:cc,Imacr:12a,Iota:399,",
        "Iuml:cf,Kappa:39a,Lacute:139,Lambda:39b,Lcaron:13d,Lstrok:141,Mu:39c,Nacute:143,Ncaron:147,",
        "NewLine:a,Ntilde:d1,Nu:39d,OElig:152,Oacute:d3,Ocirc:d4,Odblac:150,Ograve:d2,Omega:3a9,",
        "Omicron:39f,Oslash:d8,Otilde:d5,Ouml:d6,Phi:3a6,Pi:3a0,Prime:2033,Psi:3a8,Racute:154,Rcaron:158,",
        "Rho:3a1,Sacute:15a,Scaron:160,Scedil:15e,Sigma:3a3,THORN:de,Tab:9,Tau:3a4,Tcaron:164,Tcedil:162,",
        "Theta:398,Uacute:da,Ucirc:db,Udblac:170,Ugrave:d9,Umacr:16a,Upsilon:3a5,Uring:16e,Uuml:dc,Xi:39e,",
        "Yacute:dd,Yuml:178,Zacute:179,Zcaron:17d,Zdot:17b,Zeta:396,aacute:e1,abreve:103,acirc:e2,",
        "acute:b4,aelig:e6,agrave:e0,alefsym:2135,alpha:3b1,amacr:101,amp:26,and:2227,ang:2220,aogon:105,",
        "apos:27,aring:e5,ast:2a,asymp:2248,atilde:e3,auml:e4,bdquo:201e,beta:3b2,bigstar:2605,brvbar:a6,",
        "bsol:5c,bull:2022,cacute:107,cap:2229,ccaron:10d,ccedil:e7,cedil:b8,cent:a2,check:2713,chi:3c7,",
        "circ:2c6,clubs:2663,colon:3a,comma:2c,cong:2245,copy:a9,crarr:21b5,cross:2717,cup:222a,curren:a4,",
        "dArr:21d3,dagger:2020,darr:2193,dash:2010,dcaron:10f,deg:b0,delta:3b4,diams:2666,divide:f7,",
        "dollar:24,eacute:e9,ecaron:11b,ecirc:ea,egrave:e8,emacr:113,empty:2205,emsp:2003,ensp:2002,",
        "eogon:119,epsilon:3b5,equiv:2261,eta:3b7,eth:f0,euml:eb,euro:20ac,excl:21,exist:2203,female:2640,",
        "fnof:192,forall:2200,frac12:bd,frac14:bc,frac34:be,frasl:2044,gamma:3b3,gbreve:11f,ge:2265,",
        "grave:60,gt:3e,hArr:21d4,harr:2194,hearts:2665,hellip:2026,hyphen:2010,iacute:ed,icirc:ee,",
        "iexcl:a1,igrave:ec,imacr:12b,image:2111,infin:221e,inodot:131,int:222b,iota:3b9,iquest:bf,",
        "isin:2208,iuml:ef,kappa:3ba,lArr:21d0,lacute:13a,lambda:3bb,lang:2329,laquo:ab,larr:2190,",
        "lcaron:13e,lceil:2308,lcub:7b,ldquo:201c,le:2264,lfloor:230a,lowast:2217,lowbar:5f,loz:25ca,",
        "lpar:28,lrm:200e,lsaquo:2039,lsqb:5b,lsquo:2018,lstrok:142,lt:3c,macr:af,male:2642,mdash:2014,",
        "micro:b5,middot:b7,minus:2212,mu:3bc,nabla:2207,nacute:144,nbsp:a0,ncaron:148,ndash:2013,ne:2260,",
        "ni:220b,not:ac,notin:2209,nsub:2284,ntilde:f1,nu:3bd,num:23,oacute:f3,ocirc:f4,odblac:151,",
        "oelig:153,ograve:f2,oline:203e,omega:3c9,omicron:3bf,oplus:2295,or:2228,ordf:aa,ordm:ba,",
        "oslash:f8,otilde:f5,otimes:2297,ouml:f6,para:b6,part:2202,percnt:25,period:2e,permil:2030,",
        "perp:22a5,phi:3c6,phone:260e,pi:3c0,piv:3d6,plus:2b,plusmn:b1,pound:a3,prime:2032,prod:220f,",
        "prop:221d,psi:3c8,quest:3f,quot:22,rArr:21d2,racute:155,radic:221a,rang:232a,raquo:bb,rarr:2192,",
        "rcaron:159,rceil:2309,rcub:7d,rdquo:201d,real:211c,reg:ae,rfloor:230b,rho:3c1,rlm:200f,rpar:29,",
        "rsaquo:203a,rsqb:5d,rsquo:2019,sacute:15b,sbquo:201a,scaron:161,scedil:15f,sdot:22c5,sect:a7,",
        "semi:3b,shy:ad,sigma:3c3,sigmaf:3c2,sim:223c,sol:2f,spades:2660,star:2606,starf:2605,sub:2282,",
        "sube:2286,sum:2211,sup:2283,sup1:b9,sup2:b2,sup3:b3,supe:2287,szlig:df,tau:3c4,tcaron:165,",
        "tcedil:163,there4:2234,theta:3b8,thetasym:3d1,thinsp:2009,thorn:fe,tilde:2dc,times:d7,trade:2122,",
        "uArr:21d1,uacute:fa,uarr:2191,ucirc:fb,udblac:171,ugrave:f9,umacr:16b,uml:a8,upsih:3d2,",
        "upsilon:3c5,uring:16f,uuml:fc,verbar:7c,weierp:2118,xi:3be,yacute:fd,yen:a5,yuml:ff,zacute:17a,",
        "zcaron:17e,zdot:17c,zeta:3b6,zwj:200d,zwnj:200c,",
    )
}
