package com.dezgre.mobile;
import java.math.BigDecimal;
import java.util.*;
import java.util.regex.*;
import org.json.JSONArray;
import org.json.JSONObject;

/** Declarative exact payment templates. Never execute remotely supplied regex or return raw text. */
final class UniversalPayRule {
    private static final Pattern PRIVATE=Pattern.compile("(?iu)\\b(otp|pin|clave|contraseña|c[oó]digo|verificaci[oó]n|token|saldo|retiro|enviado|enviaste|compraste|compra|cargo|d[eé]bito|inicio de sesi[oó]n|autenticaci[oó]n|password|login|security code|one.time|balance|withdrawal|debit)\\b");
    private static final Pattern TOKEN=Pattern.compile("\\{([^{}]+)\\}");
    private static final String MONEY="(?:0|[1-9][0-9]{0,6})(?:[.,][0-9]{2})?";
    private static final String NAME="[\\p{L}\\p{M}][\\p{L}\\p{M} .'-]{0,71}\\*{0,8}";
    private static final String RECEIVER="[\\p{L}\\p{M}][\\p{L}\\p{M}\\p{N} .'-]{3,99}";
    final String title,mode,revision,pkg,marker,amountMarker;
    final boolean senderAllowed;
    final List<String> templates;
    private final List<Compiled> compiled;
    private UniversalPayRule(String title,String mode,String revision,String pkg,String marker,String amountMarker,boolean senderAllowed,List<String> templates,List<Compiled> compiled){
        this.title=title;this.mode=mode;this.revision=revision;this.pkg=pkg;this.marker=marker;this.amountMarker=amountMarker;this.senderAllowed=senderAllowed;this.templates=templates;this.compiled=compiled;
    }
    private static String norm(String s){return s==null?"":s.replaceAll("[\\s\\u00a0]+"," ").trim();}
    private static boolean literal(String s,int max){return s.length()>=2&&s.length()<=max&&!s.contains("{")&&!s.contains("}")&&!PRIVATE.matcher(s).find();}
    private static boolean currencyAdjacent(String t,String marker){int i=t.indexOf("{amount}");return i>=0&&(t.substring(0,i).trim().endsWith(marker)||t.substring(i+8).trim().startsWith(marker));}
    boolean receiverRequired(){return "IDENTIFIED_BUSINESS_RECEIVER".equals(mode);}
    String fingerprint(){return revision+"\n"+pkg+"\n"+title+"\n"+marker+"\n"+amountMarker+"\n"+mode+"\n"+senderAllowed+"\n"+new org.json.JSONArray(templates).toString();}
    static boolean masked(String s){return s!=null&&s.length()<=80&&s.matches("[\\p{L}\\p{M}][\\p{L}\\p{M} .'-]*\\*{1,8}")&&!PRIVATE.matcher(s).find();}
    private static final class Compiled {
        final Pattern regex;final List<String> fields;
        Compiled(Pattern regex,List<String> fields){this.regex=regex;this.fields=fields;}
    }
    static UniversalPayRule from(JSONObject a){
        try{
            String title=norm(a.optString("title")),mode=a.optString("mode"),revision=a.optString("revision"),pkg=a.optString("packageName"),marker=norm(a.optString("incomingMarker")),amountMarker=norm(a.optString("amountMarker"));
            if(a.optInt("version")!=3||!literal(title,120)||!literal(marker,120)||!literal(amountMarker,16)||amountMarker.matches(".*[0-9].*")||!revision.matches("[a-f0-9]{64}")||pkg.length()>200||!pkg.matches("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+")||!"PEN".equals(a.optString("currency"))||!(a.opt("senderLabel") instanceof Boolean)||!("EXCLUSIVE_BUSINESS_APP".equals(mode)||"IDENTIFIED_BUSINESS_RECEIVER".equals(mode)))return null;
            JSONArray array=a.optJSONArray("templates");if(array==null||array.length()<1||array.length()>6)return null;
            List<String> templates=new ArrayList<>();List<Compiled> compiled=new ArrayList<>();
            for(int i=0;i<array.length();i++){
                Object raw=array.get(i);if(!(raw instanceof String)||((String)raw).length()>500)return null;
                String t=norm((String)raw),plain=t.replaceAll("\\{(?:amount|sender|receiver)\\}","");
                if(templates.contains(t)||plain.contains("{")||plain.contains("}")||PRIVATE.matcher(plain).find()||(!title.contains(marker)&&!plain.contains(marker))||!currencyAdjacent(t,amountMarker)||Pattern.compile("\\}\\s*\\{").matcher(t).find())return null;
                Matcher token=TOKEN.matcher(t);int pos=0;StringBuilder expression=new StringBuilder("\\A");List<String> fields=new ArrayList<>();
                while(token.find()){
                    String field=token.group(1);if(fields.contains(field))return null;
                    String atom="amount".equals(field)?MONEY:"sender".equals(field)?NAME:"receiver".equals(field)?RECEIVER:null;
                    if(atom==null)return null;
                    expression.append(Pattern.quote(t.substring(pos,token.start()))).append("(").append(atom).append(")");
                    fields.add(field);pos=token.end();
                }
                if(!fields.contains("amount")||fields.contains("receiver")!="IDENTIFIED_BUSINESS_RECEIVER".equals(mode))return null;
                expression.append(Pattern.quote(t.substring(pos))).append("\\z");templates.add(t);compiled.add(new Compiled(Pattern.compile(expression.toString()),fields));
            }
            return new UniversalPayRule(title,mode,revision,pkg,marker,amountMarker,a.optBoolean("senderLabel"),templates,compiled);
        }catch(Exception ignored){return null;}
    }
    PayNoticeParser.Incoming parse(String heading,String body,String receiverHash){
        if(body==null||body.length()>1500||heading==null||heading.length()>1500||!title.equals(norm(heading))||PRIVATE.matcher(heading).find()||PRIVATE.matcher(body).find())return null;
        if(receiverRequired()&&(receiverHash==null||receiverHash.length()!=64))return null;
        String text=norm(body);PayNoticeParser.Incoming result=null;
        for(Compiled c:compiled){
            Matcher m=c.regex.matcher(text);if(!m.matches())continue;
            if(result!=null)return null; // ambiguous format
            try{
                long cents=0;String sender=null;
                for(int i=0;i<c.fields.size();i++){
                    String value=m.group(i+1),field=c.fields.get(i);
                    if("amount".equals(field))cents=new BigDecimal(value.replace(',','.')).movePointRight(2).longValueExact();
                    else if("receiver".equals(field)&&!NotificationSoundCache.hash(norm(value)).equals(receiverHash))return null;
                    else if("sender".equals(field)&&senderAllowed&&masked(value))sender=value;
                }
                if(cents<1||cents>100000000L)return null;
                result=new PayNoticeParser.Incoming(cents,sender,null);
            }catch(Exception ignored){return null;}
        }
        return result;
    }
}
