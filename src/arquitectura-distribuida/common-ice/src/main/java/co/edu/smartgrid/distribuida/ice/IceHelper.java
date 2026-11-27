package co.edu.smartgrid.distribuida.ice;

import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.InitializationData;
import com.zeroc.Ice.Properties;
import com.zeroc.Ice.Util;

import java.util.Map;

/** Utilidades para inicializar y cerrar {@link Communicator} de ZeroC Ice de forma uniforme. */
public final class IceHelper {

    private IceHelper() { }

    public static Communicator initialize(Map<String, String> overrides) {
        Properties props = Util.createProperties();
        if (overrides != null) {
            overrides.forEach(props::setProperty);
        }
        InitializationData initData = new InitializationData();
        initData.properties = props;
        return Util.initialize(initData);
    }

    public static void registerShutdownHook(Communicator communicator) {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                communicator.shutdown();
            } catch (Exception ignored) { }
        }, "ice-shutdown"));
    }
}
