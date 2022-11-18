using System.Collections.Generic; 
namespace CondorCCGUI{ 

    public class ObjectFilter    {
        public string AlarmText { get; set; } 
        public string Action { get; set; } 
        public List<Criterion> Criteria { get; set; } 
        public string Quantifier { get; set; } 
    }

}