package com.biometric.logic;

public class NewLockRequest extends Request
{
	private int newLockPin;
	private boolean validAdminCert;
	private int interfaceSelected;
	private int securityLevel;
	
	public NewLockRequest(String username, String password, int pin, int interfaceNumber, int level)
	{
		super(username, password);
		newLockPin = pin;
		interfaceSelected = interfaceNumber;
		securityLevel = level;
		
		validAdminCert = super.validate();
	}
	
	public String Execute()
	{
		if(!validAdminCert)
		{
			return "Invalid Admin Credentials!";
		}
		
		boolean success = (GlobalFlags.interfaces.get(interfaceSelected)).addLock(newLockPin, securityLevel, this);
		
		if(!success)
		{
			return "Invalid pin number!";
		}
		
		return "Lock added to pin: "+newLockPin;
	}
}