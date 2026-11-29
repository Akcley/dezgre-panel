package com.dezgre.mobile;
import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class)
public class PayDeliveryStateTest {
    @Test public void stableIdentityAndDistinctPayments(){
        String id=PayDeliveryState.eventId("scope","account","bank-key",1000);
        assertEquals(id,PayDeliveryState.eventId("scope","account","bank-key",1000));
        assertNotEquals(id,PayDeliveryState.eventId("scope","account","bank-key",1001));
        assertNotEquals(id,PayDeliveryState.eventId("scope","account","other-key",1000));
        assertNotEquals(id,PayDeliveryState.eventId("other","account","bank-key",1000));
    }
    @Test public void onlyExplicitAckFinishes()throws Exception{
        assertFalse(PayDeliveryState.confirmed(new JSONObject()));
        assertFalse(PayDeliveryState.confirmed(new JSONObject().put("accepted",false).put("duplicate",false)));
        assertFalse(PayDeliveryState.confirmed(new JSONObject().put("accepted","true")));
        assertTrue(PayDeliveryState.confirmed(new JSONObject().put("accepted",true)));
        assertTrue(PayDeliveryState.confirmed(new JSONObject().put("duplicate",true)));
    }
    @Test public void acknowledgementSurvivesNewRead(){
        Context c=ApplicationProvider.getApplicationContext();String id=PayDeliveryState.eventId("s","a","n",1);
        assertFalse(PayDeliveryState.acknowledged(c,id));assertTrue(PayDeliveryState.markAcknowledged(c,id));
        assertTrue(PayDeliveryState.acknowledged(c.getApplicationContext(),id));
    }
}
