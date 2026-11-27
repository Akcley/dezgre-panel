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
    private PayNoticeParser(){}
}
