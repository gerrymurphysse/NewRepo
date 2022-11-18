using System.Collections.Generic; 
namespace CondorCCGUI{

    using Newtonsoft.Json;
    using System;
    using System.Collections;
    using System.Collections.Generic;
    using System.IO;

    public class Settings    {
       /* public bool SSLCertificateVerification { get; set; } 
        public bool Debug { get; set; } */
        public Device Device { get; set; } 
        public Heartbeat Heartbeat { get; set; }
       /* public int? HttpTimeoutSeconds { get; set; } 
        public int? AlarmSearchFrequency { get; set; } 
        public ProcessedEvents LastProcessed { get; set; } 
        public string SubSiteRegEx { get; set; } 
        public SettingsHeartbeat Heartbeat { get; set; } 
        public CC CC { get; set; } 
        public SSE SSE { get; set; } 
        public Filters Filters { get; set; } 
        public List<SubSite> SubSites { get; set; } */
    }

}