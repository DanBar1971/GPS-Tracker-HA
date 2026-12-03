package pt.ha.gpstracker;
import org.junit.Test;
import static org.junit.Assert.*;
public class EcoPolicyTest {
 @Test public void stationaryUsesBalancedPower(){ EcoPolicy.Plan p=EcoPolicy.choose(EcoPolicy.Motion.STILL,70,false,15); assertEquals(900000L,p.intervalMs); assertFalse(p.highAccuracy); }
 @Test public void travelUsesHighAccuracy(){ EcoPolicy.Plan p=EcoPolicy.choose(EcoPolicy.Motion.TRAVEL,70,false,15); assertEquals(30000L,p.intervalMs); assertTrue(p.highAccuracy); }
 @Test public void lowBatteryOverridesTravel(){ EcoPolicy.Plan p=EcoPolicy.choose(EcoPolicy.Motion.TRAVEL,19,false,15); assertEquals(600000L,p.intervalMs); assertFalse(p.highAccuracy); }
 @Test public void chargingOverridesLowBattery(){ assertEquals(10000L,EcoPolicy.choose(EcoPolicy.Motion.STILL,10,true,15).intervalMs); }
 @Test public void uncertainFixIsNotStationary(){ assertEquals(EcoPolicy.Motion.UNKNOWN,EcoPolicy.classify(false,0,false,0,0,10)); }
 @Test public void stationaryRequiresRepeatedEvidence(){ assertEquals(EcoPolicy.Motion.UNKNOWN,EcoPolicy.classify(true,0,true,5,20,1)); assertEquals(EcoPolicy.Motion.STILL,EcoPolicy.classify(true,0,true,5,20,2)); }
 @Test public void classifyTravel(){assertEquals(EcoPolicy.Motion.TRAVEL,EcoPolicy.classify(true,7,false,0,0,0));}
 @Test public void movementBeyondUncertainty(){assertEquals(EcoPolicy.Motion.WALK,EcoPolicy.classify(false,0,true,200,40,0));}
}
