package com.biometric.logic;

public class CredentialsChange extends Request
{
	private String newUsername, newPassword;
	private String oldUsername, oldPassword;
	private String newName, oldName;
	private boolean requestValid;
	private CredentialsChangeType changeRequested;

	public CredentialsChange(String adminUsername, String adminPassword, String field1, String field2, CredentialsChangeType request)
	{
		super(adminUsername, adminPassword);
		changeRequested = request;
		requestValid = super.validate();

		switch(changeRequested)
		{
			case NEW_USER:
				newUsername = field1;
				newPassword = field2;
				break;
			case PASSWORD_UPDATE:
				oldPassword = field1;
				newPassword = field2;
				break;
			case USERNAME_UPDATE:
				oldUsername = field1;
				newUsername = field2;
				break;
			case NAME_UPDATE:
				oldName = field1;
				newName = field2;
				break;
			default:
				requestValid = false;
				break;
		}
	}

	public String Execute()
	{
		if(!requestValid)
		{
			return "Invalid Request Type!";
		}

		try
		{
			switch(changeRequested)
			{
				case NEW_USER:
					return addUser();
				case PASSWORD_UPDATE:
					return passwordUpdate();
				case USERNAME_UPDATE:
					return usernameUpdate();
				case NAME_UPDATE:
					return nameUpdate();
				default:
					return "Invalid Request Type!";
			}
		}
		catch (IllegalArgumentException e)
		{
			return "Error "+e.getMessage()+"!";
		}
	}

	private String addUser()
	{
		return "Error adding users is not supported yet!";
	}

	private String passwordUpdate()
	{
		return "Error password updates are not supported yet!";
	}

	private String usernameUpdate()
	{
		GlobalFlags.users.updateUserID(oldUsername, newUsername);
		return "Successful Update!";
	}

	private String nameUpdate()
	{
		GlobalFlags.users.updateUser(oldName, newName);
		return "Successful Update!";
	}
}
