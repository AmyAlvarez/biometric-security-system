package com.biometric.logic;

abstract class Request
{
	private String currentUsername, currentPassword;
	
	public Request(String username, String password)
	{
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

	public abstract String Execute();
}