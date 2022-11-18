// using System.Xml.Serialization;
// XmlSerializer serializer = new XmlSerializer(typeof(Config));
// using (StringReader reader = new StringReader(xml))
// {
//    var test = (Config)serializer.Deserialize(reader);
// }

using System.Collections.Generic;
using System;

public class EcoAlarmSettings
{
    public string SiteName { get; set; }
    public int SiteID { get; set; }
    public string SiteChecksum { get; set; }
}

public class ClientHeartbeat
{
    public string Url { get; set; }
    public string ClientID { get; set; }
    public int Interval { get; set; }
}

public class ObjectHeartbeats
{
    public object Url { get; set; }
    public object Objects { get; set; }
}

public class GSM
{
    public object SmsDestination { get; set; }
    public object Port { get; set; }
    public int Baudrate { get; set; }
}

public class HTTP
{
    public string TransmissionIDUrl { get; set; }
    public string SendDataUrl { get; set; }
}

public class HTTPProxy
{
    public object ProxyAddress { get; set; }
    public object ProxyDomain { get; set; }
    public object ProxyUsername { get; set; }
    public string ProxyPassword { get; set; }
}

public class ObjectFilterSelection
{
    public DateTime LastModified { get; set; }
    public string TechnicalDesignation { get; set; }
    public string AlarmText { get; set; }
    public bool CaseSensitive { get; set; }
    public string Positioning { get; set; }
    public bool Active { get; set; }
}

public class Filters
{
    public List<ObjectFilterSelection> ObjectFilterSelection { get; set; }
    public List<IntFilterSelection> IntFilterSelection { get; set; }
}

public class ObjectFilter
{
    public string ResultInclusionLogic { get; set; }
    public string FilterMode { get; set; }
    public Filters Filters { get; set; }
}

public class IntFilterSelection
{
    public string Criterion { get; set; }
    public int Value { get; set; }
    public bool Active { get; set; }
    public DateTime LastModified { get; set; }
}

public class PriorityFilter
{
    public string FilterMode { get; set; }
    public Filters Filters { get; set; }
}

public class KeywordFilter
{
    public string FilterMode { get; set; }
    public object Filters { get; set; }
}

public class Platform
{
    public string Name { get; set; }
    public string SCS { get; set; }
    public string SUS { get; set; }
    public string HostInstance { get; set; }
    public string Project { get; set; }
    public string AuthenticationType { get; set; }
    public object Username { get; set; }
    public string Password { get; set; }
    public ObjectFilter ObjectFilter { get; set; }
    public PriorityFilter PriorityFilter { get; set; }
    public KeywordFilter KeywordFilter { get; set; }
    public object ReportLocation { get; set; }
    public bool ProcessReportsFromCurrentDayOnly { get; set; }
    public int ProcessReportsTimeOfDay { get; set; }
    public DateTime LastReportProcessed { get; set; }
    public bool ResetDatabaseTables { get; set; }
    public bool ResetDatabaseTriggers { get; set; }
}

public class Config
{
    public EcoAlarmSettings EcoAlarmSettings { get; set; }
    public ClientHeartbeat ClientHeartbeat { get; set; }
    public ObjectHeartbeats ObjectHeartbeats { get; set; }
    public GSM GSM { get; set; }
    public HTTP HTTP { get; set; }
    public HTTPProxy HTTPProxy { get; set; }
    public Platform Platform { get; set; }
    public object Debug { get; set; }
}

