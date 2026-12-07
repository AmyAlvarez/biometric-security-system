package com.biometric.logic;

// A template class for all subclass requests
abstract class Request
{
	// Stores the admin credentials for validation 
	private String currentUsername, currentPassword;
	
	// Generated with every new Request subclass to help validate the request 
	public Request(String username, String password)
	{
		// Stores info locally
		currentUsername = username;
		currentPassword = password;
	}	
	
	// Admin check: the username is an employee ID (e.g. EMP001) of an active user with the
	// Administrator permission, and the password is that user's log-access password.
	// Same check CredentialsChange uses. Call it from Execute() (background thread), not from a
	// constructor, because it queries the database.
	protected boolean validate()
	{
		return GlobalFlags.passwords != null
			&& GlobalFlags.passwords.verifyEmployeePassword(currentUsername, currentPassword);
	}

	// Prototype method for executing each of the subclass request
	public abstract String Execute();
}