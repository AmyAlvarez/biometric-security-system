package com.biometric.logic;

// NewLockRequest objects are generated whenever a user wants to add on a new lock to the system.
public class NewLockRequest extends Request
{
	// Stores where the lock is connected, the asociated camera, and the access level required to open it:
	// newLockPin = where the lock is connected
	// interfaceSelected = the asociated camera
	// securityLevel = the access level required to open it
	private int newLockPin, interfaceSelected, securityLevel;
	
	// Generate a NewLockRequest to add a new lock
	// Each NewLockRequest must begin with a valid adminPassword & adminEmployeeId.
	public NewLockRequest(String username, String password, int pin, int interfaceNumber, int level)
	{
		// Generates a standard Request object for validation
		super(username, password);

		// Intializes new lock info 
		newLockPin = pin;
		interfaceSelected = interfaceNumber;
		securityLevel = level;
	}
	
	// Call to attempt to add a new lock
	@Override
	public String Execute()
	{
		// Validates that the associated camera exists
        if (GlobalFlags.interfaces.size() > interfaceSelected)
        {
            // We have been unable to find selected camera
            return "Error associated camera does not exist!";
        }

		// Validates the adminEmployeeId & adminPassword to ensure sensitive info is protected
        if(!super.validate())
        {
            // The associated admin cert (adminEmployeeId & adminPassword) is invalid
            return "Invalid Admin Credentials! Use an active administrator employee ID and password.";
        }
		
		// Attempts to add the lock
		try
		{
			// Tries to generate a new lock and returns wehter or not it was a success
			boolean success = (GlobalFlags.interfaces.get(interfaceSelected)).addLock(newLockPin, securityLevel, this);
			
			// Checks if the add failed (without error thrown)
			if(!success)
			{
				// Failed without error thrown (user requested and invalid or taken pin #)
				return "Invalid pin number!";
			}
		}
		catch (IllegalArgumentException error)
        {
            // There was an error with generating the new lock
            return "Error: " + error.getMessage();
        }
		
		// Returns that adding the lock was successful 
		return "Lock added to pin: "+newLockPin;
	}
}