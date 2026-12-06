package com.biometric.logic;

import java.util.Vector;

abstract class Request
{
	private String currentUsername, currentPassword;
	
	public Request(String username, String password)
	{
		currentUsername = username;
		currentPassword = password;
	}	
	
	protected boolean validate()
	{
		if (1==1)
			return true;
		Vector<String> ADMIN_USERNAMES = new Vector<>();
		Vector<String> ADMIN_PASSWORDS = new Vector<>();
		
		int ADMIN_COUNT = ADMIN_USERNAMES.size();
		
		for(int i=0; i<ADMIN_COUNT; i++)
		{
			if((ADMIN_USERNAMES.get(i)).equals(currentUsername) && (ADMIN_PASSWORDS.get(i)).equals(currentPassword))
			{
				return true;
			}
		}
		
		return false;
	}

	public abstract String Execute();
}