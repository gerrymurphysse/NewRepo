using System;
namespace CondorCCGUI{ 

    public class Event    {
        public DateTime AlertTime { get; set; } 
        public DateTime TransTime { get; set; } 
        public int AlarmState { get; set; } 
        public int EventID { get; set; } 
    }

}