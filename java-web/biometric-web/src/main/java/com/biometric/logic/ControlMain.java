package com.biometric.logic;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.Arrays;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import com.biometric.biometric_web.BiometricWebApplication;
import com.biometric.biometric_web.AccessLogService;
import com.biometric.biometric_web.LockStatusService;
import com.biometric.biometric_web.UserService;
import com.biometric.biometric_web.LogAccessPasswordService;
import com.biometric.biometric_web.LogPasswordSetup;

public class ControlMain
{
	public static void main(String[] args)
	{
		// Set the first admin password from a terminal before starting the server/GUI.
		if (Arrays.asList(args).contains("--setup-log-password"))
		{
			LogPasswordSetup.main(new String[0]);
			return;
		}
		boolean startedByPython = Arrays.asList(args).contains("--from-python");
		boolean showGui = Arrays.asList(args).contains("--gui");

		if(!startedByPython)
		{
			fight();
		}

		SpringApplication application = new SpringApplication(BiometricWebApplication.class);
		// Spring defaults to headless mode; desktop controls need AWT enabled.
		application.setHeadless(!showGui);
		ConfigurableApplicationContext spring = application.run(args);
		GlobalFlags.accessLogs = spring.getBean(AccessLogService.class);
		GlobalFlags.lockStates = spring.getBean(LockStatusService.class);
		GlobalFlags.users = spring.getBean(UserService.class);
		GlobalFlags.passwords = spring.getBean(LogAccessPasswordService.class);

		Thread bridge = new Thread(new PythonBridge());
		bridge.start();

		if (showGui)
		{
			RequestGui.open();
		}
	}

	private static void fight()
	{
		try (Socket old = new Socket(InetAddress.getLoopbackAddress(), PythonBridge.PORT);
			PrintWriter out = new PrintWriter(old.getOutputStream(), true);
			BufferedReader in = new BufferedReader(new InputStreamReader(old.getInputStream())))
		{
			old.setSoTimeout(2000);
			System.out.println("Another instance is running, asking it to shut down");
			out.println("SHUTDOWN");
			in.readLine();
		}
		catch (SocketTimeoutException e)
		{
			System.out.println("No reply to SHUTDOWN, waiting to see if the port frees up anyway");
		}
		catch (IOException e)
		{
			return;
		}

		for(int i=0; i<50; i++)
		{
			try (Socket probe = new Socket(InetAddress.getLoopbackAddress(), PythonBridge.PORT))
			{

			}
			catch (IOException e)
			{
				return;
			}
			try
			{
				Thread.sleep(200);
			}
			catch (InterruptedException e)
			{
				return;
			}
		}
	}
}
