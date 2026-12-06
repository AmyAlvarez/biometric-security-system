package com.biometric.logic;

public class NewLockRequest extends Request
{
	private int newLockPin;
	private int interfaceSelected;
	private int securityLevel;
	
	public NewLockRequest(String username, String password, int pin, int interfaceNumber, int level)
	{
		super(username, password);
		newLockPin = pin;
		interfaceSelected = interfaceNumber;
		securityLevel = level;
	}
	
	public String Execute()
	{
		if(!super.validate())
		{
			return "Invalid Admin Credentials! Use an active administrator employee ID and password.";
		}
		
		boolean success = (GlobalFlags.interfaces.get(interfaceSelected)).addLock(newLockPin, securityLevel, this);
		
		if(!success)
		{
			return "Invalid pin number!";
		}
		
		return "Lock added to pin: "+newLockPin;
	}
}