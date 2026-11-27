package com.dezgre.mobile;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Version 1 declarative adapter: deliberately rejects any format that is ambiguous.
 * Only a numeric amount is returned. No raw text, sender, balance or code leaves this parser. */
final class PayNoticeParser {
    private static final Pattern AMOUNT=Pattern.compile("(?:0|[1-9][0-9]{0,6})(?:[.,][0-9]{2})?");
    private static final Pattern PRIVATE=Pattern.compile("(?iu)\\b(otp|pin|clave|contraseña|c[oó]digo|verificaci[oó]n|token|saldo|retiro|enviado|enviaste|compraste|compra|cargo|d[eé]bito)\\b");
    static String normalize(String value) {
        return value==null?"":value.trim().replaceAll("[\\t\\u00a0 ]+"," ");
    }
    static Long amount(String title,String body,String incoming,String amountMarker,String receiverMarker,String receiverHash) {
        incoming=normalize(incoming); amountMarker=normalize(amountMarker); receiverMarker=normalize(receiverMarker);
        if(incoming.length()<2||amountMarker.length()<2||receiverMarker.length()<2||receiverHash.length()!=64)return null;
        String joined=(title==null?"":title)+"\n"+(body==null?"":body);
        if(joined.length()>1500||PRIVATE.matcher(joined).find())return null;
        int incomingCount=0,receiverCount=0,amountCount=0;
        Long cents=null;
        for(String raw:joined.split("\\r?\\n",-1)){
            String line=normalize(raw);
            if(line.isEmpty())continue;
            if(line.startsWith(receiverMarker+" ")){
                String recipient=normalize(line.substring(receiverMarker.length()));
                if(recipient.length()<4||!NotificationSoundCache.hash(recipient).equals(receiverHash))return null;
                receiverCount++;continue;
            }
            if(line.equals(incoming)){incomingCount++;continue;}
            if(line.startsWith(incoming+" ")){
                incomingCount++;line=normalize(line.substring(incoming.length()));
            }
            if(line.startsWith(amountMarker)){
                String number=normalize(line.substring(amountMarker.length()));
                Matcher matcher=AMOUNT.matcher(number);
                if(!matcher.matches())return null;
                try{
                    long value=new BigDecimal(number.replace(',','.')).movePointRight(2).longValueExact();
                    if(value<1||value>100000000L)return null;
                    cents=value;amountCount++;continue;
                }catch(Exception ignored){return null;}
            }
            // Unknown lines, including private details or a second identity, are never accepted.
            return null;
        }
        return incomingCount==1&&receiverCount==1&&amountCount==1?cents:null;
    }
    static final class Incoming {
        final long cents;final String sender,verificationCode,notificationTitle;
        Incoming(long cents,String sender,String verificationCode){this(cents,sender,verificationCode,null);}
        Incoming(long cents,String sender,String verificationCode,String notificationTitle){this.cents=cents;this.sender=sender;this.verificationCode=verificationCode;this.notificationTitle=notificationTitle;}
    }
    // V2 accepts only the exact incoming Yape notice. The receipt comparison code
    // is distinct from authentication OTPs; preserve exactly three digits, including zeroes.
    static Incoming yape(String title,String body,String expectedTitle,String marker,String currency,String suffix){
        if(!normalize(title).equals(expectedTitle)||body==null||body.length()>1500||
                marker.isEmpty()||currency.isEmpty()||suffix.isEmpty())return null;
        String text=normalize(body.replace('\n',' ').replace('\r',' '));
        int cut=text.indexOf(suffix);
        String verificationCode=null;
        if(cut>=0){
            String tail=normalize(text.substring(cut+suffix.length()));
            if(tail.matches("[0-9]{3}\\.?"))verificationCode=tail.substring(0,3);
            // Never forward unexpected suffix content (OTP, PIN, or private text).
            text=normalize(text.substring(0,cut));
        }
        if(PRIVATE.matcher(text).find())return null;
        String boundary=" "+marker+" ";
        int at=text.indexOf(boundary);
        if(at<=0||text.indexOf(boundary,at+boundary.length())>=0)return null;
        String sender=normalize(text.substring(0,at));
        String money=normalize(text.substring(at+boundary.length()));
        if(!money.startsWith(currency))return null;
        money=normalize(money.substring(currency.length()));
        if(money.endsWith("."))money=normalize(money.substring(0,money.length()-1));
        if(!AMOUNT.matcher(money).matches())return null;
        // Permit letter-only names in a recognized payment format, but only return
        // the already masked sender label. Never transmit an unmasked name.
        if(sender.length()>80||!sender.matches("[\\p{L}\\p{M}][\\p{L}\\p{M} .'-]*\\*{0,8}"))return null;
        String masked=sender.matches("[\\p{L}\\p{M}][\\p{L}\\p{M} .'-]*\\*{1,8}")?sender:null;
        try{
            long cents=new BigDecimal(money.replace(',','.')).movePointRight(2).longValueExact();
            return cents>=1&&cents<=100000000L?new Incoming(cents,masked,verificationCode):null;
        }catch(Exception ignored){return null;}
    }
    private PayNoticeParser(){}
}
