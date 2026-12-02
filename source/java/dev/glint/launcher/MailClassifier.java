package dev.glint.launcher;

import java.util.*;
import java.util.regex.Pattern;

/**
 * On-device sorting into iPhone Mail's categories. Nothing leaves the phone.
 *
 * Primary: people and anything time-sensitive (personal senders, replies to you, codes and same-day deliveries).
 * Transactions: receipts, orders, shipping and delivery, bank and payment confirmations.
 * Updates: newsletters, social and account notifications, list mail.
 * Promotions: marketing (bulk mail with sale and offer language).
 * A sender the user moves to another category stays there (remembered per address and per business).
 */
final class MailClassifier {
  private MailClassifier(){}
  static final int PRIMARY=0,TRANSACTIONS=1,UPDATES=2,PROMOTIONS=3;
  static final String[] NAMES={"Primary","Transactions","Updates","Promotions"};
  // iPhone dark-mode tints for each category.
  static final int[] COLORS={0xFF0A84FF,0xFF30D158,0xFF8E8CFA,0xFFFF4F79};

  static final Pattern NOREPLY=Pattern.compile("(^|[._+-])(no-?reply|do-?not-?reply|donotreply|noreply|notifications?|notify|alerts?|mailer|bounce|news(letter)?|marketing|promo(tions)?|offers|deals|updates?|info|hello|hi|team|support|service|receipts?|orders?|billing|invoice|accounts?|security|digest|automated|auto|system|admin|members?|rewards|shop|store|sales|email|mail|contact|feedback|community|tracking|shipment|shipping|ship-confirm|confirm|confirmation|statements?|payments?|bills?|events|calendar|reply|replies|digest|edm|crm|newsletters?)([._+-]|@|$)");
  static final Pattern TX=Pattern.compile("\\b(receipt|your order|order (confirm|#|number|no\\.?|placed|received|shipped|update|status)|order\\s*#?\\s*\\d|shipped|shipping (confirm|update|notification)|has shipped|out for delivery|delivered|delivery (update|scheduled|confirmation|attempt)|arriving|tracking (number|#|info)|track your|invoice|payment (received|confirmation|confirmed|successful|due|scheduled|processed|failed|declined|reminder)|you paid|you sent|you received|you've been paid|paid you|sent you \\$|purchase|transaction|statement (is )?(ready|available)|e-?statement|bill (is )?(ready|due)|your bill|refund|charged|deposit|withdrawal|transfer (to|from|complete)|booking (confirm|reference)|reservation (confirm|#|number)|itinerary|e-?ticket|boarding pass|confirmation (number|code|#)|subscription (confirm|renew)|renewal|your trip|ride receipt|pickup|ready for pickup|autopay|direct deposit|balance)\\b",Pattern.CASE_INSENSITIVE);
  static final Pattern PROMO=Pattern.compile("(\\d{1,2}\\s?% off|\\$\\d+ off|\\bsale\\b|\\bdeals?\\b|\\bdiscount|\\bsave (up to|\\$|\\d)|\\boffer|limited[- ]time|free shipping|\\bcoupon|promo code|\\bpromo\\b|use code|exclusive|new arrivals|last chance|ends (today|tonight|soon|sunday|midnight)|black friday|cyber monday|clearance|shop (now|the)|buy (now|one)|don'?t miss|just for you|early access|flash|doorbuster|members?[- ]only|\\bbogo\\b|gift (guide|idea)|hurry|today only|\\bsavings?\\b|lowest price|special (offer|price)|% off|treat yourself|new collection|restock|back in stock|book now|upgrade now|try (it )?free|free trial|unlock|reward points|bonus)",Pattern.CASE_INSENSITIVE);
  static final Pattern UPD=Pattern.compile("\\b(newsletter|digest|weekly|daily|monthly|roundup|recap|update|updates|news|new post|new episode|issue #?\\d+|edition|security alert|new sign-?in|sign-?in (attempt|alert)|login|logged in|password (changed|reset)|account (update|activity|alert|notice)|privacy policy|terms of (service|use)|notification|reminder|commented|mentioned you|replied to|liked|followed you|new follower|invited you|connection request|tagged you|shared (a|an|with)|sent you a message|new message from|webinar|event|announcement|changelog|release notes|what's new|survey|feedback)\\b",Pattern.CASE_INSENSITIVE);
  static final Pattern URGENT=Pattern.compile("\\b(verification code|security code|one-?time (pass(code|word)|code)|\\bOTP\\b|your code|login code|sign-?in code|2fa|two-factor|confirm your (email|account|sign-?in)|verify your (email|account|identity)|password reset|reset your password|unusual (sign-?in|activity)|out for delivery|arriving today|delivered today|delivery today|is here|at your door|flight (delay|change|cancel)|gate change|check in now|boarding|appointment (reminder|tomorrow|today)|payment (failed|declined)|action required|urgent|expires (today|in \\d+ (hours|minutes)))\\b",Pattern.CASE_INSENSITIVE);
  static final Pattern SUBJECT_REPLY=Pattern.compile("^\\s*(re|aw|sv|antw|r|rif|vs|odp)\\s*(\\[\\d+\\])?\\s*:",Pattern.CASE_INSENSITIVE);

  static final Set<String> TX_DOMAINS=set("ups.com","fedex.com","usps.com","dhl.com","ontrac.com","amazon.com","paypal.com","venmo.com","squareup.com","square.com","cash.app","stripe.com","chase.com","bankofamerica.com","wellsfargo.com","capitalone.com","americanexpress.com","aexp.com","discover.com","citi.com","usbank.com","schwab.com","fidelity.com","vanguard.com","coinbase.com","zellepay.com","doordash.com","ubereats.com","grubhub.com","instacart.com","lyft.com","airbnb.com","booking.com","expedia.com","delta.com","united.com","aa.com","southwest.com","jetblue.com","alaskaair.com","shopify.com","shop.app","ebay.com","etsy.com","target.com","walmart.com","bestbuy.com","costco.com","homedepot.com","lowes.com","apple.com","itunes.com","stubhub.com","ticketmaster.com","seatgeek.com","opentable.com","resy.com","afterpay.com","klarna.com","affirm.com","sofi.com","ally.com","marcus.com","wise.com","revolut.com","intuit.com","turbotax.com");
  static final Set<String> SOCIAL=set("facebookmail.com","facebook.com","instagram.com","linkedin.com","twitter.com","x.com","github.com","gitlab.com","slack.com","discord.com","reddit.com","redditmail.com","nextdoor.com","youtube.com","medium.com","substack.com","pinterest.com","tiktok.com","threads.net","quora.com","meetup.com","eventbrite.com","strava.com","figma.com","notion.so","atlassian.net","google.com","accounts.google.com","microsoft.com","dropbox.com","zoom.us","spotify.com","netflix.com","patreon.com","vimeo.com","behance.net","dribbble.com","producthunt.com");
  static final Set<String> FREEMAIL=set("gmail.com","googlemail.com","icloud.com","me.com","mac.com","outlook.com","hotmail.com","live.com","msn.com","yahoo.com","ymail.com","aol.com","proton.me","protonmail.com","pm.me","fastmail.com","hey.com","zoho.com","gmx.com","gmx.net","mail.com","yandex.com","comcast.net","verizon.net","att.net","sbcglobal.net","cox.net","earthlink.net");
  static Set<String> set(String... a){return new HashSet<>(Arrays.asList(a));}

  /** Registrable domain, roughly: the last two labels, three for two-letter country second levels. */
  static String business(String addr){
    int at=addr.lastIndexOf('@');String d=at>=0?addr.substring(at+1):addr;String[] p=d.split("\\.");
    if(p.length<=2)return d;String sld=p[p.length-2];
    if(p[p.length-1].length()==2&&(sld.length()<=3||sld.equals("com")||sld.equals("co")))return p[p.length-3]+"."+sld+"."+p[p.length-1];
    return sld+"."+p[p.length-1];
  }
  /** Digest group: a business for company mail, the address itself for personal mailboxes. */
  static String groupKey(MailStore.Msg m){String b=business(m.fromAddr);return FREEMAIL.contains(b)?m.fromAddr:b;}

  static int classify(MailStore.Msg m,Map<String,Integer> overrides,String me){
    if(m.category>=0)return m.category;
    int c=compute(m,overrides,me);m.category=c;return c;
  }
  static int compute(MailStore.Msg m,Map<String,Integer> overrides,String me){
    String addr=m.fromAddr;String biz=business(addr);
    Integer o=overrides.get(addr);if(o==null)o=overrides.get(biz);if(o!=null&&o>=0&&o<=3)return o;
    String local=addr.contains("@")?addr.substring(0,addr.indexOf('@')):addr;
    String text=m.subject+" • "+m.preview;
    boolean list=!m.unsub.isEmpty()||!m.listId.isEmpty()||m.prec.equals("bulk")||m.prec.equals("list")||m.prec.equals("junk")||!m.feedback.isEmpty();
    boolean auto=!m.auto.isEmpty()&&!m.auto.startsWith("no");
    boolean robot=NOREPLY.matcher(local+"@").find()||local.contains("noreply")||local.contains("no-reply");
    boolean fromMe=me!=null&&!me.isEmpty()&&addr.equalsIgnoreCase(me);
    boolean replyThread=!m.irt.isEmpty()||!m.refs.isEmpty()||SUBJECT_REPLY.matcher(m.subject).find();
    boolean personalName=m.fromName.trim().split("\\s+").length>=2&&!m.fromName.matches(".*(?i)(team|support|news|store|shop|inc|llc|ltd|app|club|service|bank|account|notification|alerts?|orders?|hq|from|via|the |@).*");
    boolean freemail=FREEMAIL.contains(biz);
    long age=System.currentTimeMillis()-m.date;

    boolean company=!freemail&&!personalName;
    int t0=hits(TX,text)*2+(TX_DOMAINS.contains(biz)?2:0);
    // Strong commerce signals from a business win over reply headers (shipping notices often thread).
    if(company&&(robot||list||TX_DOMAINS.contains(biz))&&t0>=4&&!URGENT.matcher(text).find())return TRANSACTIONS;
    // Time-sensitive mail stays in Primary while it matters.
    if(URGENT.matcher(text).find()&&age<36L*3600_000L)return PRIMARY;
    // People: real conversations, never bulk.
    if(!list&&!auto&&!robot&&(replyThread||freemail||personalName||fromMe))return PRIMARY;
    if(!list&&replyThread&&!robot&&!(company&&TX_DOMAINS.contains(biz)))return PRIMARY;

    int t=t0;
    int p=hits(PROMO,text)*2+(list?1:0)+(m.subject.contains("%")||m.subject.contains("$")?1:0)+(m.subject.matches("(?s).*\\p{So}.*")&&list?1:0);
    int u=hits(UPD,text)*2+(SOCIAL.contains(biz)?3:0)+(m.listId.isEmpty()?0:1);
    // Receipts usually come without List-Unsubscribe; marketing almost always has it.
    if(t>=2&&t>=p)return TRANSACTIONS;
    if(list){if(p>=3&&p>u)return PROMOTIONS;if(u>=2)return UPDATES;if(p>=2)return PROMOTIONS;if(t>=2)return TRANSACTIONS;return UPDATES;}
    if(robot||auto){if(p>=4)return PROMOTIONS;return UPDATES;}
    if(p>=6)return PROMOTIONS;
    return PRIMARY;
  }
  static int hits(Pattern p,String s){java.util.regex.Matcher m=p.matcher(s);int n=0;while(m.find()&&n<4)n++;return n;}

  /** Thread identity: subject without reply/forward prefixes. */
  static String normalSubject(String s){
    String x=s==null?"":s.trim();
    for(int k=0;k<6;k++){String y=x.replaceFirst("(?i)^\\s*(re|fw|fwd|aw|wg|sv|vs|tr|rif|antw)\\s*(\\[\\d+\\])?\\s*:\\s*","").replaceFirst("^\\[[^\\]]{1,40}\\]\\s*","");if(y.equals(x))break;x=y;}
    return x.toLowerCase(Locale.ROOT).trim();
  }
}

/** A category digest: one business's messages in a non-Primary category, newest first. */
final class MailDigest {
  String key,name;int category,unread;MailStore.Msg latest;final java.util.ArrayList<MailStore.Msg> msgs=new java.util.ArrayList<>();
}
