package com.dezgre.mobile;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.*;
import org.json.JSONArray;
import org.json.JSONObject;

/** Server-owned exact templates. Fixed typed captures only; no arbitrary remote regex or code. */
final class UniversalPayRule {
    private static final Pattern PRIVATE=Pattern.compile("(?iu)\\b(otp|pin|clave|contraseña|c[oó]digo|verificaci[oó]n|token|saldo|retiro|enviado|enviaste|compraste|compra|cargo|d[eé]bito|inicio de sesi[oó]n|autenticaci[oó]n|password|login|security code|one.time|balance|withdrawal|debit)\\b");
    private static final Pattern AUTH=Pattern.compile("(?iu)\\b(otp|pin|clave|contraseña|token|saldo|retiro|inicio de sesi[oó]n|autenticaci[oó]n|password|login|one.time|balance|withdrawal|debit)\\b");
    private static final Pattern TOKEN=Pattern.compile("\\{([^{}]+)\\}");
    private static final String MONEY="(?:0|[1-9][0-9]{0,6})(?:[.,][0-9]{2})?";
    private static final String NAME="[\\p{L}\\p{M}][\\p{L}\\p{M} .'-]{0,71}\\*{0,8}";
    private static final String RECEIVER="[\\p{L}\\p{M}][\\p{L}\\p{M}\\p{N} .'-]{3,99}";
    final String title,mode,revision,pkg,marker,amountMarker,receiptCodeMarker,senderPolicy;
    final boolean senderAllowed,caseInsensitive,flexibleSpaces,optionalFinalPeriod;
    final List<String> templates,titles;
    private final List<Compiled> compiled;
    private UniversalPayRule(String title,String mode,String revision,String pkg,String marker,String amountMarker,String receiptCodeMarker,String senderPolicy,boolean senderAllowed,boolean caseInsensitive,boolean flexibleSpaces,boolean optionalFinalPeriod,List<String> titles,List<String> templates,List<Compiled> compiled){
        this.title=title;this.mode=mode;this.revision=revision;this.pkg=pkg;this.marker=marker;this.amountMarker=amountMarker;this.receiptCodeMarker=receiptCodeMarker;this.senderPolicy=senderPolicy;this.senderAllowed=senderAllowed;this.caseInsensitive=caseInsensitive;this.flexibleSpaces=flexibleSpaces;this.optionalFinalPeriod=optionalFinalPeriod;this.titles=titles;this.templates=templates;this.compiled=compiled;
    }
    private static String norm(String s){return s==null?"":s.replaceAll("[\\s\\u00a0]+"," ").trim();}
    private static String fold(String s,boolean ci){return ci?s.toLowerCase(Locale.ROOT):s;}
    private static boolean literal(String s,int max){return s.length()>=2&&s.length()<=max&&!s.contains("{")&&!s.contains("}")&&!PRIVATE.matcher(s).find();}
    private static boolean currencyAdjacent(String t,String marker){int i=t.indexOf("{amount}");return i>=0&&(t.substring(0,i).trim().endsWith(marker)||t.substring(i+8).trim().startsWith(marker));}
    boolean receiverRequired(){return "IDENTIFIED_BUSINESS_RECEIVER".equals(mode);}
    boolean receiptAllowed(){return !receiptCodeMarker.isEmpty();}
    String fingerprint(){return revision+"\n"+pkg+"\n"+title+"\n"+marker+"\n"+amountMarker+"\n"+mode+"\n"+senderAllowed+"\n"+senderPolicy+"\n"+receiptCodeMarker+"\n"+caseInsensitive+"\n"+flexibleSpaces+"\n"+optionalFinalPeriod+"\n"+new JSONArray(titles)+"\n"+new JSONArray(templates);}
    static boolean masked(String s){return s!=null&&s.length()<=80&&s.matches("[\\p{L}\\p{M}][\\p{L}\\p{M} .'-]*\\*{1,8}")&&!PRIVATE.matcher(s).find();}
    private static String safeSender(String s,String policy){
        if(masked(s))return s;
        if(!"MASK_FULL".equals(policy)||s==null||!s.matches(NAME)||PRIVATE.matcher(s).find())return null;
        String[] parts=norm(s).split(" ");
        String first=parts[0];
        // Keep a short label, never the entire unmasked name.
        if(parts.length==1)return first.substring(0,Math.min(3,first.length()))+"*";
        String last=parts[parts.length-1];
        String label=first+" "+last.substring(0,Math.min(3,Math.max(1,last.length()-1)))+"*";
        return masked(label)?label:null;
    }
    private static String literalRegex(String chunk,boolean flexible,boolean amountBefore,boolean amountAfter){
        if(!flexible)return Pattern.quote(chunk);
        StringBuilder out=new StringBuilder();int i=0;
        while(i<chunk.length()){
            int j=i;
            if(chunk.charAt(i)==' '){
                while(j<chunk.length()&&chunk.charAt(j)==' ')j++;
                out.append((i==0&&amountBefore)||(j==chunk.length()&&amountAfter)?" *":" +");
            }else{
                while(j<chunk.length()&&chunk.charAt(j)!=' ')j++;
                out.append(Pattern.quote(chunk.substring(i,j)));
            }
            i=j;
        }
        return out.toString();
    }
    private static final class Compiled{
        final Pattern regex;final List<String> fields;
        Compiled(Pattern regex,List<String> fields){this.regex=regex;this.fields=fields;}
    }
    static UniversalPayRule from(JSONObject a){
        try{
            String title=norm(a.optString("title")),mode=a.optString("mode"),revision=a.optString("revision"),pkg=a.optString("packageName"),marker=norm(a.optString("incomingMarker")),amountMarker=norm(a.optString("amountMarker")),receipt=norm(a.optString("receiptCodeMarker")),policy=a.optString("senderPolicy","MASKED_ONLY");
            boolean ci=a.optBoolean("caseInsensitive"),flex=a.optBoolean("flexibleSpaces"),period=a.optBoolean("optionalFinalPeriod"),senderAllowed=a.optBoolean("senderLabel");
            if(a.optInt("version")!=3||!literal(title,120)||!literal(marker,120)||!literal(amountMarker,16)||amountMarker.matches(".*[0-9].*")||!revision.matches("[a-f0-9]{64}")||pkg.length()>200||!pkg.matches("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+")||!"PEN".equals(a.optString("currency"))||!(a.opt("senderLabel") instanceof Boolean)||!("EXCLUSIVE_BUSINESS_APP".equals(mode)||"IDENTIFIED_BUSINESS_RECEIVER".equals(mode))||!("MASKED_ONLY".equals(policy)||"MASK_FULL".equals(policy))||(!senderAllowed&&!"MASKED_ONLY".equals(policy)))return null;
            // This typed field is available only for a receipt marker authorized by the server;
            // authentication keywords, arbitrary placeholders and receiver mode are forbidden.
            if(!receipt.isEmpty()&&(receipt.length()<2||receipt.length()>120||receipt.contains("{")||receipt.contains("}")||AUTH.matcher(receipt).find()||!"EXCLUSIVE_BUSINESS_APP".equals(mode)))return null;
            List<String> titles=new ArrayList<>();JSONArray titleArray=a.optJSONArray("titles");
            if(titleArray==null)titles.add(title);else{
                if(titleArray.length()<1||titleArray.length()>8)return null;
                Set<String> unique=new HashSet<>();
                for(int i=0;i<titleArray.length();i++){Object x=titleArray.get(i);if(!(x instanceof String))return null;String value=norm((String)x);if(!literal(value,120)||!unique.add(fold(value,ci)))return null;titles.add(value);}
                if(!titles.contains(title))return null;
            }
            JSONArray array=a.optJSONArray("templates");if(array==null||array.length()<1||array.length()>6)return null;
            List<String> templates=new ArrayList<>();List<Compiled> compiled=new ArrayList<>();Set<String> unique=new HashSet<>();
            for(int i=0;i<array.length();i++){
                Object raw=array.get(i);if(!(raw instanceof String)||((String)raw).length()>500)return null;
                String t=norm((String)raw);
                if(period&&t.endsWith("."))t=t.substring(0,t.length()-1);
                boolean hasReceipt=t.contains("{receipt3}");
                String receiptTail=receipt+" {receipt3}";
                if(hasReceipt&&(receipt.isEmpty()||!fold(t,ci).endsWith(fold(receiptTail,ci))))return null;
                String safe=hasReceipt?t.substring(0,t.length()-receiptTail.length()):t;
                String plain=safe.replaceAll("\\{(?:amount|sender|receiver)\\}","");
                boolean titleMarker=true;for(String v:titles)if(!fold(v,ci).contains(fold(marker,ci)))titleMarker=false;
                if(!unique.add(fold(t,ci))||plain.contains("{")||plain.contains("}")||PRIVATE.matcher(plain).find()||(!titleMarker&&!fold(plain,ci).contains(fold(marker,ci)))||!currencyAdjacent(t,amountMarker)||Pattern.compile("\\}\\s*\\{").matcher(t).find())return null;
                Matcher token=TOKEN.matcher(t);int pos=0;String previous="";StringBuilder expression=new StringBuilder("\\A");List<String> fields=new ArrayList<>();
                while(token.find()){
                    String field=token.group(1);if(fields.contains(field))return null;
                    String atom="amount".equals(field)?MONEY:"sender".equals(field)?NAME:"receiver".equals(field)?RECEIVER:"receipt3".equals(field)&&hasReceipt?"[0-9]{3}":null;
                    if(atom==null)return null;
                    expression.append(literalRegex(t.substring(pos,token.start()),flex,"amount".equals(previous),"amount".equals(field))).append("(").append(atom).append(")");
                    fields.add(field);pos=token.end();previous=field;
                }
                if(!fields.contains("amount")||fields.contains("receiver")!="IDENTIFIED_BUSINESS_RECEIVER".equals(mode))return null;
                expression.append(literalRegex(t.substring(pos),flex,"amount".equals(previous),false));
                if(period)expression.append("\\.?");expression.append("\\z");
                templates.add(t);compiled.add(new Compiled(Pattern.compile(expression.toString(),ci?Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE:0),fields));
            }
            return new UniversalPayRule(title,mode,revision,pkg,marker,amountMarker,receipt,policy,senderAllowed,ci,flex,period,titles,templates,compiled);
        }catch(Exception ignored){return null;}
    }
    PayNoticeParser.Incoming parse(String heading,String body,String receiverHash){
        if(body==null||body.length()>1500||heading==null||heading.length()>1500||PRIVATE.matcher(heading).find()||AUTH.matcher(body).find())return null;
        String canonical=null;for(String t:titles)if(fold(t,caseInsensitive).equals(fold(norm(heading),caseInsensitive))){canonical=t;break;}
        if(canonical==null||receiverRequired()&&(receiverHash==null||receiverHash.length()!=64))return null;
        String text=norm(body);PayNoticeParser.Incoming result=null;
        for(Compiled c:compiled){
            Matcher m=c.regex.matcher(text);if(!m.matches())continue;
            if(result!=null)return null;
            try{
                long cents=0;String sender=null,code=null;String safeText=text;
                for(int i=0;i<c.fields.size();i++){
                    String value=m.group(i+1),field=c.fields.get(i);
                    if("amount".equals(field))cents=new BigDecimal(value.replace(',','.')).movePointRight(2).longValueExact();
                    else if("receiver".equals(field)){if(PRIVATE.matcher(value).find()||!NotificationSoundCache.hash(norm(value)).equals(receiverHash))return null;}
                    else if("sender".equals(field)){if(PRIVATE.matcher(value).find())return null;if(senderAllowed)sender=safeSender(value,senderPolicy);}
                    else if("receipt3".equals(field)){
                        int start=m.start(i+1);String prefix=text.substring(0,start).trim();
                        if(!fold(prefix,caseInsensitive).endsWith(fold(receiptCodeMarker,caseInsensitive)))return null;
                        safeText=prefix.substring(0,prefix.length()-receiptCodeMarker.length());code=value;
                    }
                }
                if(cents<1||cents>100000000L||PRIVATE.matcher(safeText).find())return null;
                result=new PayNoticeParser.Incoming(cents,sender,code,canonical);
            }catch(Exception ignored){return null;}
        }
        return result;
    }
}
